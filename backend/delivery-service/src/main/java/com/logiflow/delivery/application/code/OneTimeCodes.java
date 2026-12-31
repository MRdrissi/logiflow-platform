package com.logiflow.delivery.application.code;

import com.logiflow.delivery.application.code.CodeCheck.Result;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.entities.OneTimeCode;
import com.logiflow.delivery.domain.model.enums.CodePurpose;
import com.logiflow.delivery.domain.repository.OneTimeCodeStore;
import com.logiflow.delivery.domain.service.SmsSender;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.regex.Pattern;

// One-time codes of the pickup, the drop-off and the return. The value exists only in the SMS.
// The caller owns the transaction, which also saves the arrival or the collection.
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OneTimeCodes {

    private static final Logger LOGGER = LoggerFactory.getLogger(OneTimeCodes.class);
    private static final Pattern SIX_DIGITS = Pattern.compile("[0-9]{6}");

    private final OneTimeCodeStore store;
    private final SmsSender sms;
    private final Clock clock;
    private final Random random;

    // Slow and salted: six digits are too few for a plain hash.
    private final PasswordEncoder encoder = new BCryptPasswordEncoder();

    @Autowired
    public OneTimeCodes(OneTimeCodeStore store, SmsSender sms, Clock clock) {
        this(store, sms, clock, new SecureRandom());
    }

    OneTimeCodes(OneTimeCodeStore store, SmsSender sms, Clock clock, Random random) {
        this.store = store;
        this.sms = sms;
        this.clock = clock;
        this.random = random;
    }

    // The code of an arrival. The code of a previous driver or of a failed attempt is
    // replaced, and its resends and errors are forgotten.
    public CodeStatus start(Delivery delivery, CodePurpose purpose) {
        return send(delivery, purpose, true);
    }

    // The first code, or a new one that replaces the previous code.
    public CodeStatus send(Delivery delivery, CodePurpose purpose) {
        return send(delivery, purpose, false);
    }

    private CodeStatus send(Delivery delivery, CodePurpose purpose, boolean restart) {

        Instant now = clock.instant();
        List<OneTimeCode> codes = store.lock(delivery.id());
        Optional<OneTimeCode> current = find(codes, purpose);
        if (!restart) {
            current.ifPresent(code -> code.requireResendable(now));
        }

        String value = newValue(codes);
        String hash = encoder.encode(value);
        OneTimeCode code = current.filter(previous -> !restart).map(previous -> previous.replace(hash, now))
                .orElseGet(() -> OneTimeCode.first(delivery.id(), purpose, hash, now));

        if (current.isPresent()) {
            store.update(code);
        } else {
            store.insert(code);
        }

        sendAfterCommit(delivery, purpose, value);

        return CodeStatus.of(code);
    }

    // Empty before the first code.
    public Optional<CodeStatus> status(UUID deliveryId, CodePurpose purpose) {
        return find(store.lock(deliveryId), purpose).map(CodeStatus::of);
    }

    // A refusal is returned, not thrown: a rollback would forget the error.
    public CodeCheck verify(UUID deliveryId, CodePurpose purpose, String value) {

        // A typing mistake of the form does not count as an error.
        if (value == null || !SIX_DIGITS.matcher(value).matches()) {
            throw new IllegalArgumentException("The code must have six digits");
        }

        Instant now = clock.instant();
        Optional<OneTimeCode> found = find(store.lock(deliveryId), purpose);

        if (found.isEmpty()) {
            return new CodeCheck(Result.NOT_SENT, 0);
        }

        OneTimeCode code = found.get();

        return switch (code.state(now)) {
            case CONSUMED -> new CodeCheck(Result.ALREADY_USED, 0);
            case BLOCKED -> new CodeCheck(Result.BLOCKED, 0);
            case EXPIRED -> new CodeCheck(Result.EXPIRED, 0);
            case USABLE -> {
                boolean accepted = encoder.matches(value, code.hash());
                OneTimeCode checked = accepted ? code.consume(now) : code.fail();
                store.update(checked);
                yield new CodeCheck(accepted ? Result.ACCEPTED : Result.WRONG,
                        checked.attemptsLeft());
            }
        };
    }

    // To recognize a repeated confirmation, after the code is consumed.
    public boolean wasUsedWith(UUID deliveryId, CodePurpose purpose, String value) {
        return value != null && find(store.lock(deliveryId), purpose)
                .filter(code -> code.consumedAt() != null)
                .filter(code -> encoder.matches(value, code.hash()))
                .isPresent();
    }

    private static Optional<OneTimeCode> find(List<OneTimeCode> codes, CodePurpose purpose) {
        return codes.stream().filter(code -> code.purpose() == purpose).findFirst();
    }

    // Each code differs from those of the other purposes, and a new code from the one it replaces.
    private String newValue(List<OneTimeCode> codes) {
        while (true) {
            String value = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
            if (codes.stream().noneMatch(code -> encoder.matches(value, code.hash()))) {
                return value;
            }
        }
    }

    // Nothing is sent for a rolled back command. If the message fails, the code stays
    // valid and the driver can ask for another one.
    private void sendAfterCommit(Delivery delivery, CodePurpose purpose, String value) {

        String phoneNumber = (purpose == CodePurpose.DROP_OFF ? delivery.destination() : delivery.pickup())
                .contact().phoneNumber();
        String text = "LogiFlow: %s is your %s code for %s. Give it to the driver only %s. It expires in %d minutes."
                .formatted(value, switch (purpose) {
                            case PICKUP -> "pickup";
                            case DROP_OFF -> "delivery";
                            case RETURN -> "return";
                        }, delivery.reference(),
                        switch (purpose) {
                            case PICKUP -> "when you hand over the parcel";
                            case DROP_OFF -> "in person";
                            case RETURN -> "when you have the parcel back";
                        },
                        OneTimeCode.VALIDITY.toMinutes());

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    sms.send(phoneNumber, text);
                } catch (RuntimeException exception) {
                    // The message of the exception could repeat the text.
                    LOGGER.warn("Code not sent: deliveryId={}, purpose={}, error={}",
                            delivery.id(), purpose, exception.getClass().getSimpleName());
                }
            }
        });
    }
}
