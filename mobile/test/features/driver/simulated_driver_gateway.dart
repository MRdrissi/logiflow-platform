import 'dart:convert';

import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/driver/data/driver_api_service.dart';
import 'package:mobile/features/driver/data/driver_repository.dart';

import 'driver_fixtures.dart' as fixtures;

/// Answers the driver requests like the Gateway, with the state rules of
/// docs/contracts/driver-service/v1.md. It replaces only the HTTP client, so
/// the application code is the same as with the real Gateway.
class SimulatedDriverGateway {
  static const _base = '/api/drivers/me';

  Json? driver = {...fixtures.driver};
  final missions = <Json>[
    {...fixtures.mission},
  ];
  int routeVersion = 1;

  /// Time of the next recorded change.
  DateTime now = DateTime.utc(2027, 1, 10, 12, 3);

  /// Overrides the simulated answer when it returns a response.
  Future<http.Response>? Function(http.Request request)? intercept;

  final requests = <http.Request>[];

  late final http.Client client = MockClient(respond);

  Future<http.Response> respond(http.Request request) async {
    requests.add(request);
    return await intercept?.call(request) ?? answer(request);
  }

  /// A repository with a valid session, for the widget tests.
  DriverRepository repository() => DriverRepository(
    DriverApiService(
      ApiClient(
        client: client,
        accessToken: () => 'token',
        renewAccessToken: () async => null,
      ),
    ),
  );

  void setAvailability(String availability) {
    final offline = availability == 'OFFLINE';
    driver = {
      ...driver!,
      'availability': availability,
      'shiftStartedAt': offline
          ? null
          : driver!['shiftStartedAt'] ?? _instant(now),
      'version': (driver!['version'] as int) + 1,
      'updatedAt': _instant(now),
    };
  }

  /// The client cancels, or the system chooses another driver.
  void removeMission(String deliveryId, {String status = 'CANCELLED'}) {
    final mission = _find(deliveryId)!;
    mission['status'] = status;
    mission['removedAt'] = _instant(now);
    routeVersion++;
  }

  /// The parcel was handed over to the recipient.
  void completeMission(String deliveryId) {
    final mission = _find(deliveryId)!;
    mission['status'] = 'COMPLETED';
    mission['completedAt'] = _instant(now);
  }

  /// The system closed the delivery without a handover.
  void failMission(String deliveryId) {
    completeMission(deliveryId);
    _find(deliveryId)!['status'] = 'FAILED';
  }

  http.Response answer(http.Request request) {
    final path = request.url.path;
    if (!(request.headers['Authorization'] ?? '').startsWith('Bearer ')) {
      return http.Response('', 401);
    }
    if (path != _base && !path.startsWith('$_base/')) {
      return http.Response('', 404);
    }
    if (driver == null) return error(404, 'DRIVER_NOT_FOUND', path);

    final segments = path.substring(_base.length).split('/').skip(1).toList();
    return switch ((request.method, segments)) {
      ('GET', []) => json(driver!),
      ('POST', ['shift', 'start']) => _startShift(path),
      ('POST', ['shift', 'end']) => _endShift(path),
      ('GET', ['missions']) => json(missions),
      ('GET', ['missions', final id]) => _mission(id, path),
      ('POST', ['missions', final id, 'acknowledge']) => _acknowledge(id, path),
      ('GET', ['route']) => _route(null, path),
      ('GET', ['routes', final reference]) => _route(reference, path),
      _ => http.Response('', 404),
    };
  }

  http.Response _startShift(String path) {
    if (driver!['accountStatus'] == 'SUSPENDED') {
      return error(409, 'ACCOUNT_SUSPENDED', path);
    }
    if (driver!['availability'] == 'OFFLINE') setAvailability('AVAILABLE');
    return json(driver!);
  }

  http.Response _endShift(String path) {
    if (driver!['availability'] == 'BUSY') {
      return error(409, 'DRIVER_BUSY', path);
    }
    if (driver!['availability'] != 'OFFLINE') setAvailability('OFFLINE');
    return json(driver!);
  }

  http.Response _mission(String id, String path) {
    final mission = _find(id);
    return mission == null
        ? error(404, 'MISSION_NOT_FOUND', path)
        : json(mission);
  }

  http.Response _acknowledge(String id, String path) {
    final mission = _find(id);
    if (mission == null) return error(404, 'MISSION_NOT_FOUND', path);
    if (mission['removedAt'] != null) {
      return error(409, 'MISSION_REMOVED', path);
    }
    if (mission['status'] == 'ASSIGNED') {
      mission['status'] = 'ACKNOWLEDGED';
      mission['acknowledgedAt'] = _instant(now);
    }
    return json(mission);
  }

  /// One route, with a pickup and a drop-off for each remaining mission.
  http.Response _route(String? reference, String path) {
    final planned = missions.where(
      (m) => reference == null
          ? m['removedAt'] == null
          : m['route']['reference'] == reference,
    );
    if (planned.isEmpty) return error(404, 'ROUTE_NOT_FOUND', path);

    final stops = <Json>[];
    for (final m in planned.where((m) => m['removedAt'] == null)) {
      for (final (type, point) in [
        ('PICKUP', 'pickup'),
        ('DROP_OFF', 'destination'),
      ]) {
        stops.add({
          'rank': stops.length + 1,
          'type': type,
          'status': stops.isEmpty ? 'NEXT' : 'PENDING',
          'deliveryId': m['deliveryId'],
          'deliveryReference': m['reference'],
          'acknowledged': m['status'] == 'ACKNOWLEDGED',
          ...m[point] as Json,
          'estimatedArrivalAt': null,
          'completedAt': null,
        });
      }
    }
    return json({
      ...planned.first['route'] as Json,
      'version': routeVersion,
      'completedStops': 0,
      'totalStops': stops.length,
      'remainingDistanceKm': 4.2 * stops.length,
      'load': {'parcelCount': 0, 'weightKg': 0, 'volumeM3': 0},
      'stops': stops,
    });
  }

  Json? _find(String id) =>
      missions.where((m) => m['deliveryId'] == id).firstOrNull;

  static http.Response json(Object body, [int status = 200]) =>
      http.Response.bytes(utf8.encode(jsonEncode(body)), status);

  static http.Response error(int status, String code, [String path = _base]) =>
      json({
        'status': status,
        'code': code,
        'message': 'Simulated error.',
        'path': path,
        'timestamp': '2027-01-10T12:03:00Z',
      }, status);

  static String _instant(DateTime time) =>
      time.toIso8601String().replaceFirst('.000Z', 'Z');
}
