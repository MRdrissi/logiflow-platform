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

/// DRV-04. The pickup as the driver in charge sees it.
class Pickup {
  final String deliveryId;
  final DeliveryStatus status;
  final DateTime? arrivedAt;
  final DateTime? collectedAt;

  /// Declared by the client, to compare with the real parcel.
  final Parcel parcel;

  /// The sender. Null once the parcel is collected.
  final Contact? contact;
  final String? instructions;

  /// Null before the arrival and after the collection.
  final CodeState? code;

  Pickup.fromJson(Json json)
    : deliveryId = requireId(json['deliveryId'] as String),
      status = DeliveryStatus.values.firstWhere(
        (status) => status.code == json['status'],
        orElse: () => throw const FormatException('Invalid delivery status'),
      ),
      arrivedAt = parseOptionalInstant(json['arrivedAt']),
      collectedAt = parseOptionalInstant(json['collectedAt']),
      parcel = Parcel.fromJson(json['parcel'] as Json),
      contact = json['contact'] == null
          ? null
          : Contact.fromJson(json['contact'] as Json),
      instructions = json['instructions'] as String?,
      code = json['code'] == null
          ? null
          : CodeState.fromJson(json['code'] as Json);
}
