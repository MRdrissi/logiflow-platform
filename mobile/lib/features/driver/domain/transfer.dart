import '../../deliveries/domain/delivery.dart';
import '../../deliveries/domain/delivery_draft.dart';
import 'driver.dart';
import 'mission.dart';

enum TransferRole { sender, receiver }

enum TransferStatus {
  awaitingDriver('AWAITING_DRIVER'),
  awaitingHandover('AWAITING_HANDOVER'),
  awaitingReceipt('AWAITING_RECEIPT'),
  completed('COMPLETED');

  const TransferStatus(this.code);
  final String code;
}

class TransferParty {
  final String firstName;
  final String lastName;
  final String routeReference;

  String get name => '$firstName $lastName';

  TransferParty.fromJson(Json json)
    : firstName = json['firstName'] as String,
      lastName = json['lastName'] as String,
      routeReference = json['routeReference'] as String;
}

/// A parcel that goes from one driver to another after a breakdown. The sender
/// stays in charge of it until the receipt is confirmed.
class Transfer {
  final String deliveryId;
  final String deliveryReference;
  final String incidentReference;

  /// Of the signed-in driver.
  final TransferRole role;
  final TransferStatus status;
  final TransferParty from;

  /// Both are null while another driver is being searched.
  final TransferParty? to;
  final DeliveryAddress? meetingPoint;
  final MissionParcel parcel;
  final DateTime? handedOverAt;
  final DateTime? receivedAt;

  /// The delivery goes on, a few seconds after the receipt.
  final DateTime? resumedAt;

  Transfer.fromJson(Json json)
    : deliveryId = requireId(json['deliveryId'] as String),
      deliveryReference = json['deliveryReference'] as String,
      incidentReference = json['incidentReference'] as String,
      role = TransferRole.values.byName((json['role'] as String).toLowerCase()),
      status = TransferStatus.values.firstWhere(
        (status) => status.code == json['status'],
        orElse: () => throw const FormatException('Invalid transfer status'),
      ),
      from = TransferParty.fromJson(json['from'] as Json),
      to = switch (json['to']) {
        final Json to => TransferParty.fromJson(to),
        _ => null,
      },
      meetingPoint = switch (json['meetingPoint']) {
        final Json address => DeliveryAddress.fromJson(address),
        _ => null,
      },
      parcel = MissionParcel.fromJson(json['parcel'] as Json),
      handedOverAt = parseOptionalInstant(json['handedOverAt']),
      receivedAt = parseOptionalInstant(json['receivedAt']),
      resumedAt = parseOptionalInstant(json['resumedAt']) {
    if ((status == TransferStatus.awaitingDriver) != (to == null) ||
        (status == TransferStatus.awaitingReceipt && handedOverAt == null) ||
        (status == TransferStatus.completed) != (receivedAt != null)) {
      throw const FormatException('Inconsistent transfer status');
    }
  }
}
