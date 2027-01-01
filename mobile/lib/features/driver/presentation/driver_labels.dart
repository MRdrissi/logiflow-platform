import 'package:flutter/material.dart';

import '../../deliveries/domain/delivery.dart';
import '../../deliveries/domain/delivery_draft.dart';
import '../data/driver_repository.dart';
import '../domain/driver_history.dart';
import '../domain/driver_route.dart';
import '../domain/incident.dart';
import '../domain/mission.dart';

const _months = [
  'Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', //
  'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec',
];

/// Date format of the driver SFD: 11 Dec 2026. Never converts the time zone.
String dayLabel(DateTime day) =>
    '${day.day} ${_months[day.month - 1]} ${day.year}';

String clockLabel(DateTime instant) {
  final local = instant.toLocal();
  String two(int value) => value.toString().padLeft(2, '0');
  return '${two(local.hour)}:${two(local.minute)}';
}

/// `at 16:30`, with the date when the instant is not from today.
String momentLabel(DateTime instant) {
  final local = instant.toLocal();
  final day = DateUtils.isSameDay(local, DateTime.now())
      ? ''
      : 'on ${dayLabel(local)} ';
  return '${day}at ${clockLabel(local)}';
}

String windowLabel(TimeWindow window) =>
    '${clockLabel(window.startAt)} – ${clockLabel(window.endAt)}';

String addressLabel(DeliveryAddress address) => [
  address.street,
  address.city,
].map((part) => part.trim()).where((part) => part.isNotEmpty).join(', ');

String categoryLabel(ParcelCategory category) =>
    '${category.name[0].toUpperCase()}${category.name.substring(1)}';

String parcelLabel(MissionParcel parcel) => [
  categoryLabel(parcel.category),
  '${numberLabel(parcel.weightKg)} kg',
  if (parcel.fragile) 'Fragile',
].join(' · ');

/// `11 Jan 2027, 10:31`, for what is already over.
String stepTimeLabel(DateTime instant) =>
    '${dayLabel(instant.toLocal())}, ${clockLabel(instant)}';

String dimensionsLabel(Parcel parcel) =>
    '${[parcel.lengthCm, parcel.widthCm, parcel.heightCm].map(numberLabel).join(' × ')} cm';

/// `9:05`, in minutes and seconds.
String countdownLabel(Duration duration) =>
    '${duration.inMinutes}:${(duration.inSeconds % 60).toString().padLeft(2, '0')}';

String stopLabel(StopType type) => switch (type) {
  StopType.pickup => 'Pickup',
  StopType.dropOff => 'Drop-off',
  StopType.parcelReturn => 'Return to sender',
};

String reasonLabel(IncidentReason reason) => switch (reason) {
  IncidentReason.vehicleBreakdown => 'Vehicle breakdown',
  IncidentReason.senderUnavailable => 'Sender unavailable',
  IncidentReason.recipientUnavailable => 'Recipient unavailable',
  IncidentReason.parcelNotCompliant => 'Parcel does not match',
  IncidentReason.parcelRefused => 'Parcel refused',
  IncidentReason.handoverFailed => 'Handover not possible',
  IncidentReason.other => 'Other',
};

String outcomeLabel(HistoryOutcome outcome) => switch (outcome) {
  HistoryOutcome.completed => 'Completed',
  HistoryOutcome.failed => 'Failed',
  HistoryOutcome.transferred => 'Transferred',
  HistoryOutcome.reassigned => 'Reassigned',
  HistoryOutcome.cancelled => 'Cancelled',
};

/// Line of the history of a delivery. Null for a step unknown to this version.
String? deliveryStepLabel(DeliveryEvent step, HistoryDetails details) =>
    switch (step.type) {
      'DeliveryAssigned' || 'DeliveryReassigned' => 'Assigned to you',
      'DeliveryPickupStarted' => 'Left for the pickup',
      'DeliveryPickupReached' => 'Arrived at pickup',
      'DeliveryCollected' => 'Collected in ${details.pickupCity}',
      'DeliveryDropOffStarted' => 'Left for the drop-off',
      'DeliveryDropOffReached' => 'Arrived at drop-off',
      'DeliveryRecipientVerified' => 'Recipient code verified',
      'DeliveryCompleted' => 'Delivered in ${details.destinationCity}',
      'DeliveryAttemptFailed' => switch (step.operation) {
        'PICKUP' => 'Pickup attempt ${step.attempt ?? 1} failed',
        'RETURN' => 'Return attempt ${step.attempt ?? 1} failed',
        _ => 'Drop-off attempt ${step.attempt ?? 1} failed',
      },
      'DeliveryInterrupted' => 'Delivery interrupted',
      'DeliveryResumed' => 'Delivery resumed',
      'DeliveryReturnRequired' => 'Return to the sender planned',
      'DeliveryReturnStarted' => 'Left for the sender',
      'DeliveryReturnReached' => 'Arrived at the sender',
      'DeliveryReturned' => 'Returned to the sender',
      'DeliveryFailed' => 'Delivery closed as failed',
      _ => null,
    };

/// Line of the timeline of an incident.
String incidentStepLabel(IncidentStep step, IncidentReason reason) {
  final next = step.nextAttemptAt;
  final driver = step.driverName ?? 'another driver';
  return switch (step.type) {
    IncidentStepType.reported =>
      reason == IncidentReason.vehicleBreakdown
          ? 'Breakdown reported'
          : 'Incident reported',
    IncidentStepType.reassigned ||
    IncidentStepType.transferAssigned => 'Assigned to $driver',
    IncidentStepType.transferOpened => 'Searching for another driver',
    IncidentStepType.handoverConfirmed => 'Handover confirmed',
    IncidentStepType.receiptConfirmed => 'Receipt confirmed by $driver',
    IncidentStepType.attemptRescheduled =>
      next == null
          ? 'Another attempt is planned'
          : 'Next attempt from ${clockLabel(next)}',
    IncidentStepType.attemptsExhausted => 'No other attempt is possible',
    IncidentStepType.returnPlanned => 'Return to the sender planned',
    IncidentStepType.deliveryFailed => 'Delivery closed as failed',
  };
}

/// An estimate that has passed is no longer shown.
String? etaLabel(RouteStop stop) {
  final estimate = stop.estimatedArrivalAt;
  return estimate == null || estimate.isBefore(DateTime.now())
      ? null
      : 'ETA ${clockLabel(estimate)}';
}

String progressLabel(DriverRoute route) =>
    '${route.completedStops} of ${route.totalStops} stops completed';

String loadLabel(RouteLoad load) => load.parcelCount == 0
    ? 'No parcels on board'
    : '${load.parcelCount} ${load.parcelCount == 1 ? 'parcel' : 'parcels'} '
          'on board · ${numberLabel((load.weightKg * 100).round() / 100)} kg';

String distanceLabel(DriverRoute route) =>
    '${numberLabel((route.remainingDistanceKm * 10).round() / 10)} km left';

String numberLabel(double value) =>
    value.toString().replaceFirst(RegExp(r'\.0$'), '');

String driverFailureMessage(DriverFailure failure) => switch (failure) {
  DriverFailure.network =>
    'Unable to reach the server. Check your connection and try again.',
  DriverFailure.unauthorized =>
    'Your session has expired. Please sign in again.',
  DriverFailure.forbidden => 'Your account cannot access the driver space.',
  DriverFailure.profileNotFound =>
    'No driver profile is linked to this account. Contact your administrator.',
  DriverFailure.missionNotFound => 'This assignment is not available.',
  DriverFailure.routeNotFound => 'No route is planned.',
  DriverFailure.missionRemoved => 'This assignment was removed.',
  DriverFailure.driverBusy => 'Complete your route before ending your shift.',
  DriverFailure.accountSuspended =>
    'Your account is suspended. You cannot start a shift.',
  DriverFailure.parcelsAwaitingTransfer =>
    'Your parcels are still waiting for another driver.',
  DriverFailure.missionNotAcknowledged =>
    'Acknowledge this assignment before leaving.',
  DriverFailure.stopNotNext =>
    'This is not your next stop. Check your route again.',
  DriverFailure.routeNotStarted => 'This route is planned for another day.',
  DriverFailure.nextAttemptTooEarly => 'It is too early for the next attempt.',
  DriverFailure.driverOffline => 'Start your shift on Home before leaving.',
  DriverFailure.deliveryInterrupted =>
    'This delivery has not resumed yet. Try again in a moment.',
  DriverFailure.routeUpdateNotAcknowledged =>
    'Your route has changed. Acknowledge the update on Route first.',
  DriverFailure.transferNotFound => 'This transfer is not available.',
  DriverFailure.transferWithoutReceiver =>
    'No driver can receive this parcel yet. Keep it with you.',
  DriverFailure.handoverNotConfirmed =>
    'The other driver has not confirmed the handover yet.',
  DriverFailure.driverNotArrived =>
    'Report this once your arrival is recorded.',
  DriverFailure.waitNotOver =>
    'Wait ten minutes after your arrival before reporting an absence.',
  DriverFailure.missionCompleted => 'This delivery is already closed.',
  DriverFailure.incidentNotFound => 'This incident is not available.',
  DriverFailure.stepChanged =>
    'This stop has changed. Check the latest information.',
  DriverFailure.codeInvalid => 'This code is not correct.',
  DriverFailure.codeExpired => 'This code has expired. Ask for another one.',
  DriverFailure.codeBlocked =>
    'This code is blocked after three errors. Ask for another one.',
  DriverFailure.codeResendTooSoon => 'Wait one minute between two codes.',
  DriverFailure.codeResendLimitReached => 'No other code can be sent.',
  DriverFailure.validation ||
  DriverFailure.unavailable ||
  DriverFailure.invalidResponse =>
    'Service temporarily unavailable. Please try again later.',
};
