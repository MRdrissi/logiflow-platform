import '../../deliveries/domain/delivery.dart';
import '../../deliveries/domain/delivery_draft.dart';
import 'driver.dart';

/// State of a one-time code. The server never gives its value to the driver.
class CodeState {
  final DateTime expiresAt;
  final int attemptsLeft;
  final int resendsLeft;

  /// The earliest time of the next resend.
  final DateTime resendAt;

  CodeState.fromJson(Json json)
    : expiresAt = parseInstant(json['expiresAt'] as String),
      attemptsLeft = json['attemptsLeft'] as int,
      resendsLeft = json['resendsLeft'] as int,
      resendAt = parseInstant(json['resendAt'] as String);
}

/// What every stop gives to the driver in charge.
abstract class StopDetails {
  final String deliveryId;
  final DeliveryStatus status;
  final DateTime? arrivedAt;

  /// Declared by the client.
  final Parcel parcel;

  /// The sender or the recipient. Null once this stop is done.
  final Contact? contact;
  final String? instructions;

  /// Null before the arrival and once the code is used.
  final CodeState? code;

  StopDetails.fromJson(Json json)
    : deliveryId = requireId(json['deliveryId'] as String),
      status = DeliveryStatus.values.firstWhere(
        (status) => status.code == json['status'],
        orElse: () => throw const FormatException('Invalid delivery status'),
      ),
      arrivedAt = parseOptionalInstant(json['arrivedAt']),
      parcel = Parcel.fromJson(json['parcel'] as Json),
      contact = json['contact'] == null
          ? null
          : Contact.fromJson(json['contact'] as Json),
      instructions = json['instructions'] as String?,
      code = json['code'] == null
          ? null
          : CodeState.fromJson(json['code'] as Json);
}

/// DRV-04.
class Pickup extends StopDetails {
  final DateTime? collectedAt;

  Pickup.fromJson(super.json)
    : collectedAt = parseOptionalInstant(json['collectedAt']),
      super.fromJson();
}

/// DRV-05. The verification of the recipient is not the handover.
class DropOff extends StopDetails {
  final DateTime? startedAt;
  final DateTime? verifiedAt;
  final DateTime? deliveredAt;

  DropOff.fromJson(super.json)
    : startedAt = parseOptionalInstant(json['startedAt']),
      verifiedAt = parseOptionalInstant(json['verifiedAt']),
      deliveredAt = parseOptionalInstant(json['deliveredAt']),
      super.fromJson();
}

/// DRV-06. The code of the sender gives the parcel back. The system then closes
/// the delivery.
class ParcelReturn extends StopDetails {
  final DateTime? startedAt;
  final DateTime? returnedAt;

  ParcelReturn.fromJson(super.json)
    : startedAt = parseOptionalInstant(json['startedAt']),
      returnedAt = parseOptionalInstant(json['returnedAt']),
      super.fromJson();
}
