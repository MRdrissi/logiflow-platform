import '../../deliveries/domain/delivery.dart';
import '../../deliveries/domain/delivery_draft.dart';
import 'driver.dart';

/// Not the delivery status: a delivery stays Scheduled once acknowledged.
enum MissionStatus {
  assigned,
  acknowledged,

  /// The driver will receive the parcel from a driver whose vehicle broke down.
  incoming,

  /// The parcel was handed over.
  completed,

  /// Closed by the system after a failed pickup or a returned parcel.
  failed,
  cancelled,
  reassigned;

  bool get isClosed => this == completed || this == failed;
  bool get isRemoved => this == cancelled || this == reassigned;
}

/// Pickup or drop-off. The server does not expose contacts or instructions.
class MissionPoint {
  final DeliveryAddress address;
  final TimeWindow timeWindow;

  MissionPoint.fromJson(Json json)
    : address = DeliveryAddress.fromJson(json['address'] as Json),
      timeWindow = TimeWindow.ofStop(json['timeWindow'] as Json);
}

class MissionParcel {
  final ParcelCategory category;
  final double weightKg;
  final bool fragile;

  MissionParcel.fromJson(Json json)
    : category = ParcelCategory.values.byName(
        (json['category'] as String).toLowerCase(),
      ),
      weightKg = (json['weightKg'] as num).toDouble(),
      fragile = json['fragile'] as bool;
}

/// One delivery assigned to the signed-in driver.
class Mission {
  final String deliveryId;
  final String reference;
  final MissionStatus status;
  final String routeReference;
  final DateTime routeDate;
  final MissionPoint pickup;
  final MissionPoint destination;
  final MissionParcel parcel;
  final DateTime assignedAt;

  /// Kept when the mission is removed.
  final DateTime? acknowledgedAt;

  /// The driver asked to leave for the pickup. The system then decides.
  final DateTime? pickupRequestedAt;

  /// Departure to the pickup, recorded by the system.
  final DateTime? pickupStartedAt;
  final DateTime? pickupReachedAt;

  /// The same steps for the drop-off.
  final DateTime? dropOffRequestedAt;
  final DateTime? dropOffStartedAt;
  final DateTime? dropOffReachedAt;

  /// The parcel can no longer be handed over: it goes back to the sender.
  final DateTime? returnRequiredAt;
  final DateTime? returnRequestedAt;
  final DateTime? returnStartedAt;
  final DateTime? returnReachedAt;

  /// After a failed attempt, the driver may leave again from this time.
  final DateTime? nextAttemptAt;

  /// The handover, or the closure of a failed mission.
  final DateTime? completedAt;
  final DateTime? removedAt;

  bool get isRemoved => status.isRemoved;
  bool get isClosed => status.isClosed;
  bool get isOpen => !isRemoved && !isClosed;

  /// The parcel is on board and goes back to its sender.
  bool get isReturning =>
      status == MissionStatus.acknowledged && returnRequiredAt != null;

  /// The client may still cancel until the system answers.
  bool get awaitsDeparture =>
      status == MissionStatus.acknowledged &&
      pickupRequestedAt != null &&
      pickupStartedAt == null;
  bool get canAcknowledge => status == MissionStatus.assigned;

  /// A parcel to receive was added to the route, and the driver has not
  /// acknowledged this update. The server refuses any departure until then.
  bool get awaitsUpdate =>
      status == MissionStatus.incoming && acknowledgedAt == null;

  Mission.fromJson(Json json)
    : deliveryId = requireId(json['deliveryId'] as String),
      reference = json['reference'] as String,
      status = MissionStatus.values.byName(
        (json['status'] as String).toLowerCase(),
      ),
      routeReference = (json['route'] as Json)['reference'] as String,
      routeDate = parseLocalDay((json['route'] as Json)['date'] as String),
      pickup = MissionPoint.fromJson(json['pickup'] as Json),
      destination = MissionPoint.fromJson(json['destination'] as Json),
      parcel = MissionParcel.fromJson(json['parcel'] as Json),
      assignedAt = parseInstant(json['assignedAt'] as String),
      acknowledgedAt = parseOptionalInstant(json['acknowledgedAt']),
      pickupRequestedAt = parseOptionalInstant(json['pickupRequestedAt']),
      pickupStartedAt = parseOptionalInstant(json['pickupStartedAt']),
      pickupReachedAt = parseOptionalInstant(json['pickupReachedAt']),
      dropOffRequestedAt = parseOptionalInstant(json['dropOffRequestedAt']),
      dropOffStartedAt = parseOptionalInstant(json['dropOffStartedAt']),
      dropOffReachedAt = parseOptionalInstant(json['dropOffReachedAt']),
      returnRequiredAt = parseOptionalInstant(json['returnRequiredAt']),
      returnRequestedAt = parseOptionalInstant(json['returnRequestedAt']),
      returnStartedAt = parseOptionalInstant(json['returnStartedAt']),
      returnReachedAt = parseOptionalInstant(json['returnReachedAt']),
      nextAttemptAt = parseOptionalInstant(json['nextAttemptAt']),
      completedAt = parseOptionalInstant(json['completedAt']),
      removedAt = parseOptionalInstant(json['removedAt']) {
    if (isRemoved != (removedAt != null) ||
        isClosed != (completedAt != null) ||
        (status == MissionStatus.assigned && acknowledgedAt != null) ||
        (status == MissionStatus.acknowledged && acknowledgedAt == null)) {
      throw const FormatException('Inconsistent mission status');
    }
  }
}
