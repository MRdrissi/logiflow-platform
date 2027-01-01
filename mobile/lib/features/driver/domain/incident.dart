import 'package:uuid/uuid.dart';

import '../../deliveries/domain/delivery.dart';
import '../../deliveries/domain/delivery_draft.dart';
import 'driver.dart';
import 'driver_route.dart';
import 'mission.dart';

enum IncidentReason {
  /// Always concerns the whole route.
  vehicleBreakdown('VEHICLE_BREAKDOWN'),
  senderUnavailable('SENDER_UNAVAILABLE'),
  recipientUnavailable('RECIPIENT_UNAVAILABLE'),
  parcelNotCompliant('PARCEL_NOT_COMPLIANT'),
  parcelRefused('PARCEL_REFUSED'),
  handoverFailed('HANDOVER_FAILED'),

  /// Needs a description. It changes nothing by itself.
  other('OTHER');

  const IncidentReason(this.code);
  final String code;

  bool get isAbsence =>
      this == senderUnavailable || this == recipientUnavailable;

  static IncidentReason fromCode(Object? code) => values.firstWhere(
    (reason) => reason.code == code,
    orElse: () => throw const FormatException('Invalid incident reason'),
  );

  /// What can go wrong at this stop. Null during a transfer.
  static List<IncidentReason> at(StopType? stop) => switch (stop) {
    StopType.pickup => const [
      senderUnavailable,
      parcelNotCompliant,
      handoverFailed,
      other,
    ],
    StopType.dropOff => const [
      recipientUnavailable,
      parcelRefused,
      parcelNotCompliant,
      handoverFailed,
      other,
    ],
    StopType.parcelReturn => const [
      senderUnavailable,
      parcelRefused,
      parcelNotCompliant,
      handoverFailed,
      other,
    ],
    null => const [handoverFailed, other],
  };

  static const onRoute = [vehicleBreakdown, other];
}

enum IncidentStepType {
  reported('REPORTED'),

  /// Not collected yet: another driver has the delivery.
  reassigned('REASSIGNED'),

  /// On board: the parcel waits for another driver.
  transferOpened('TRANSFER_OPENED'),
  transferAssigned('TRANSFER_ASSIGNED'),
  handoverConfirmed('HANDOVER_CONFIRMED'),
  receiptConfirmed('RECEIPT_CONFIRMED'),
  attemptRescheduled('ATTEMPT_RESCHEDULED'),
  attemptsExhausted('ATTEMPTS_EXHAUSTED'),
  returnPlanned('RETURN_PLANNED'),
  deliveryFailed('DELIVERY_FAILED');

  const IncidentStepType(this.code);
  final String code;
}

class IncidentStep {
  final IncidentStepType type;
  final DateTime occurredAt;
  final String? deliveryId;

  /// The driver who takes over the delivery, or who confirms a transfer.
  final String? driverName;
  final int? attempt;
  final DateTime? nextAttemptAt;

  IncidentStep.fromJson(Json json)
    : type = IncidentStepType.values.firstWhere(
        (type) => type.code == json['type'],
        orElse: () => throw const FormatException('Invalid incident step'),
      ),
      occurredAt = parseInstant(json['occurredAt'] as String),
      deliveryId = json['deliveryId'] as String?,
      driverName = switch (json['driver']) {
        final Json driver => '${driver['firstName']} ${driver['lastName']}',
        _ => null,
      },
      attempt = json['attempt'] as int?,
      nextAttemptAt = parseOptionalInstant(json['nextAttemptAt']);
}

/// One delivery concerned, as it was when the incident was reported.
class IncidentOperation {
  final String deliveryId;
  final String deliveryReference;
  final bool parcelOnBoard;

  IncidentOperation.fromJson(Json json)
    : deliveryId = requireId(json['deliveryId'] as String),
      deliveryReference = json['deliveryReference'] as String,
      parcelOnBoard = json['parcelOnBoard'] as bool;
}

/// Reported by the signed-in driver. The system alone decides what follows.
class Incident {
  final String id;
  final String reference;
  final IncidentReason reason;
  final String? description;
  final String routeReference;
  final DateTime reportedAt;
  final List<IncidentOperation> operations;

  /// Oldest first. The first step is the report.
  final List<IncidentStep> timeline;

  IncidentStep get lastStep => timeline.last;

  IncidentStep? step(IncidentStepType type) =>
      timeline.where((step) => step.type == type).lastOrNull;

  /// Parcels of this incident that the driver still has on board.
  List<IncidentOperation> inCare(List<Mission> missions) => [
    for (final operation in operations)
      if (operation.parcelOnBoard &&
          missions.any(
            (mission) =>
                mission.deliveryId == operation.deliveryId && mission.isOpen,
          ))
        operation,
  ];

  Incident.fromJson(Json json)
    : id = requireId(json['id'] as String),
      reference = json['reference'] as String,
      reason = IncidentReason.fromCode(json['reason']),
      description = json['description'] as String?,
      routeReference = (json['route'] as Json)['reference'] as String,
      reportedAt = parseInstant(json['reportedAt'] as String),
      operations = List.unmodifiable(
        (json['operations'] as List).cast<Json>().map(
          IncidentOperation.fromJson,
        ),
      ),
      timeline = List.unmodifiable(
        (json['timeline'] as List).cast<Json>().map(IncidentStep.fromJson),
      ) {
    if (timeline.isEmpty) throw const FormatException('Empty timeline');
  }
}

typedef DevicePosition = ({double latitude, double longitude});

/// One report. Sent again with the same key, it creates a single incident.
class IncidentReport {
  static const maxDescription = 1000;

  final String commandKey = const Uuid().v4();

  /// Null when the whole route is concerned.
  final String? deliveryId;
  final IncidentReason reason;
  final String description;
  final DevicePosition? position;

  IncidentReport({
    required this.deliveryId,
    required this.reason,
    required String description,
    required this.position,
  }) : description = description.trim();

  Json toJson() => {
    'scope': deliveryId == null ? 'ROUTE' : 'DELIVERY',
    'reason': reason.code,
    'description': description.isEmpty ? null : description,
    'deliveryId': deliveryId,
    'position': switch (position) {
      null => null,
      final position => {
        'latitude': position.latitude,
        'longitude': position.longitude,
      },
    },
  };
}
