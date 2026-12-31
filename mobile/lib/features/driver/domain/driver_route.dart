import '../../deliveries/domain/delivery.dart';
import '../../deliveries/domain/delivery_draft.dart';
import 'driver.dart';

enum StopType {
  pickup('PICKUP'),
  dropOff('DROP_OFF'),

  /// An undelivered parcel goes back to its sender.
  parcelReturn('RETURN');

  const StopType(this.code);
  final String code;
}

enum StopStatus { completed, next, pending }

/// Parcels on board: picked up, not dropped off and not returned.
class RouteLoad {
  final int parcelCount;
  final double weightKg;
  final double volumeM3;

  RouteLoad.fromJson(Json json)
    : parcelCount = json['parcelCount'] as int,
      weightKg = (json['weightKg'] as num).toDouble(),
      volumeM3 = (json['volumeM3'] as num).toDouble();
}

class RouteStop {
  final int rank;
  final StopType type;
  final StopStatus status;
  final String deliveryId;
  final String deliveryReference;
  final bool acknowledged;
  final DeliveryAddress address;
  final TimeWindow timeWindow;

  /// An estimate never moves the time window.
  final DateTime? estimatedArrivalAt;
  final DateTime? completedAt;

  RouteStop.fromJson(Json json)
    : rank = json['rank'] as int,
      type = StopType.values.firstWhere(
        (type) => type.code == json['type'],
        orElse: () => throw const FormatException('Invalid stop type'),
      ),
      status = StopStatus.values.byName(
        (json['status'] as String).toLowerCase(),
      ),
      deliveryId = requireId(json['deliveryId'] as String),
      deliveryReference = json['deliveryReference'] as String,
      acknowledged = json['acknowledged'] as bool,
      address = DeliveryAddress.fromJson(json['address'] as Json),
      timeWindow = TimeWindow.fromJson(json['timeWindow'] as Json),
      estimatedArrivalAt = parseOptionalInstant(json['estimatedArrivalAt']),
      completedAt = parseOptionalInstant(json['completedAt']) {
    if ((status == StopStatus.completed) != (completedAt != null)) {
      throw const FormatException('Inconsistent stop status');
    }
  }
}

/// The system builds the route and fixes the order. The driver only reads it.
class DriverRoute {
  final String reference;
  final DateTime date;

  /// Increases with each change of the stops, including their completion.
  final int version;
  final int completedStops;
  final int totalStops;
  final double remainingDistanceKm;
  final RouteLoad load;
  final List<RouteStop> stops;

  /// The only stop that can be executed.
  RouteStop? get nextStop =>
      stops.where((stop) => stop.status == StopStatus.next).firstOrNull;

  DriverRoute.fromJson(Json json)
    : reference = json['reference'] as String,
      date = parseLocalDay(json['date'] as String),
      version = json['version'] as int,
      completedStops = json['completedStops'] as int,
      totalStops = json['totalStops'] as int,
      remainingDistanceKm = (json['remainingDistanceKm'] as num).toDouble(),
      load = RouteLoad.fromJson(json['load'] as Json),
      stops = List.unmodifiable(
        (json['stops'] as List).cast<Json>().map(RouteStop.fromJson),
      ) {
    // The first stop not completed is the next one, and no stop is skipped.
    final completed = stops
        .takeWhile((stop) => stop.status == StopStatus.completed)
        .length;
    var rank = 0;
    for (final (index, stop) in stops.indexed) {
      if (stop.rank <= rank ||
          (index == completed && stop.status != StopStatus.next) ||
          (index > completed && stop.status != StopStatus.pending)) {
        throw const FormatException('Inconsistent stops');
      }
      rank = stop.rank;
    }
    if (stops.length != totalStops || completed != completedStops) {
      throw const FormatException('Inconsistent progress');
    }
  }
}
