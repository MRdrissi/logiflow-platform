package com.logiflow.notification.infrastructure.messaging.consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// One thread per handler. Started after the other beans and stopped before them.
@Component
class MessageListener implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(MessageListener.class);
    private static final int WAIT_SECONDS = 5;
    private static final int MAX_DELAY_SECONDS = 16;
    private static final int STOP_TIMEOUT_SECONDS = 20;

    private final MessageConsumer consumer;
    private final List<MessageHandler> handlers;

    private volatile CountDownLatch stopSignal;
    private List<Thread> threads = List.of();

    MessageListener(MessageConsumer consumer, ObjectProvider<MessageHandler> handlers) {
        this.consumer = consumer;
        this.handlers = handlers.orderedStream().toList();
    }

    @Override
    public void start() {

        CountDownLatch signal = new CountDownLatch(1);
        stopSignal = signal;

        threads = handlers.stream()
                .map(handler -> new Thread(
                        () -> listen(handler, signal), "messaging-" + handler.queue()))
                .toList();
        threads.forEach(Thread::start);
    }

    // The message being processed is completed. Threads are not interrupted,
    // because an interruption could break the JDBC connection.
    @Override
    public void stop() {

        stopSignal.countDown();

        try {
            for (Thread thread : threads) {
                thread.join(TimeUnit.SECONDS.toMillis(STOP_TIMEOUT_SECONDS));
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {

        CountDownLatch signal = stopSignal;
        return signal != null && signal.getCount() > 0;
    }

    private void listen(MessageHandler handler, CountDownLatch signal) {

        LOG.info("Listening to {} as {}", handler.queue(), handler.subscriber());

        int failures = 0;

        try {
            while (signal.getCount() > 0) {
                try {
                    consumer.consumeNext(handler, WAIT_SECONDS);
                    failures = 0;
                } catch (RuntimeException exception) {
                    failures++;
                    int delay = delaySeconds(failures);
                    LOG.warn("Consumption failed on {}, next attempt in {} s: {}",
                            handler.queue(), delay, exception.getClass().getSimpleName());
                    signal.await(delay, TimeUnit.SECONDS);
                }
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }

        LOG.info("Stopped listening to {}", handler.queue());
    }

    // TxEventQ has no retry delay: 1, 2, 4, 8, then 16 seconds.
    static int delaySeconds(int failures) {
        return failures > 4 ? MAX_DELAY_SECONDS : 1 << (failures - 1);
    }
}
