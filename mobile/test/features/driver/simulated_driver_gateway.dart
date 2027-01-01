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

  /// The code of the SMS. The driver never receives it in a response.
  String smsCode = '482913';
  Json pickup = {...fixtures.pickupStep};
  Json dropOff = {...fixtures.dropOffStep};

  /// False while the system has not answered a departure.
  bool acceptsDepartures = true;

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

  void acceptDeparture(String deliveryId) {
    _find(deliveryId)!['pickupStartedAt'] = _instant(now);
    pickup['status'] = 'PICKING_UP';
  }

  void acceptDropOff(String deliveryId) {
    _find(deliveryId)!['dropOffStartedAt'] = _instant(now);
    dropOff['startedAt'] = _instant(now);
  }

  /// The parcel is on board and its drop-off is the next stop.
  void collect(String deliveryId) {
    _find(deliveryId)!
      ..['status'] = 'ACKNOWLEDGED'
      ..['acknowledgedAt'] = _instant(now)
      ..['pickupRequestedAt'] = _instant(now);
    acceptDeparture(deliveryId);
    pickup = {
      ...pickup,
      'status': 'IN_TRANSIT',
      'arrivedAt': _instant(now),
      'collectedAt': _instant(now),
      'contact': null,
      'instructions': null,
      'code': null,
    };
    setAvailability('BUSY');
    routeVersion++;
  }

  void _sendCode(Json step, {int resendsLeft = 3}) => step['code'] = {
    'expiresAt': _instant(now.add(const Duration(minutes: 10))),
    'attemptsLeft': 3,
    'resendsLeft': resendsLeft,
    'resendAt': _instant(now.add(const Duration(minutes: 1))),
  };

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
    final step = RegExp(
      r'^/api/deliveries/([^/]+)/(pickup|drop-off)(?:/(\w+))?$',
    ).firstMatch(path);
    if (step != null) {
      return _stopStep(
        request,
        step.group(1)!,
        step.group(3),
        isPickup: step.group(2) == 'pickup',
      );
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
      ('POST', ['missions', final id, 'start-pickup']) => _startPickup(
        id,
        path,
      ),
      ('POST', ['missions', final id, 'start-drop-off']) => _startDropOff(
        id,
        path,
      ),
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

  http.Response _startPickup(String id, String path) {
    final mission = _find(id)!;
    if (mission['removedAt'] != null) {
      return error(409, 'MISSION_REMOVED', path);
    }
    if (driver!['availability'] == 'OFFLINE') {
      return error(409, 'DRIVER_OFFLINE', path);
    }
    mission['pickupRequestedAt'] ??= _instant(now);
    setAvailability('BUSY');
    final answer = json(mission);
    if (acceptsDepartures) acceptDeparture(id);
    return answer;
  }

  http.Response _startDropOff(String id, String path) {
    final mission = _find(id)!;
    mission['dropOffRequestedAt'] ??= _instant(now);
    final answer = json(mission);
    if (acceptsDepartures) acceptDropOff(id);
    return answer;
  }

  http.Response _stopStep(
    http.Request request,
    String id,
    String? step, {
    required bool isPickup,
  }) {
    final path = request.url.path;
    final mission = _find(id);
    if (mission == null || mission['removedAt'] != null) {
      return error(404, 'DELIVERY_NOT_FOUND', path);
    }
    if (!isPickup && mission['returnRequiredAt'] != null) {
      return error(409, 'INVALID_DELIVERY_STATE', path);
    }
    final details = isPickup ? pickup : dropOff;
    final code = details['code'] as Json?;
    switch (step) {
      case null:
        return json(details);
      case 'arrival':
        if (mission[isPickup ? 'pickupStartedAt' : 'dropOffStartedAt'] ==
            null) {
          return error(409, 'INVALID_DELIVERY_STATE', path);
        }
        if (details['arrivedAt'] == null) {
          details['arrivedAt'] = _instant(now);
          _sendCode(details);
        }
      case 'code':
        if (now.isBefore(DateTime.parse(code!['resendAt'] as String))) {
          return error(409, 'CODE_RESEND_TOO_SOON', path);
        }
        _sendCode(details, resendsLeft: (code['resendsLeft'] as int) - 1);
      case 'confirmation' when !isPickup:
        if (details['deliveredAt'] != null) break;
        if (details['verifiedAt'] == null) {
          return error(409, 'INVALID_DELIVERY_STATE', path);
        }
        details
          ..['status'] = 'DELIVERED'
          ..['deliveredAt'] = _instant(now)
          ..['contact'] = null;
        completeMission(id);
        if (missions.every((m) => m['completedAt'] != null)) {
          setAvailability('AVAILABLE');
        }
        routeVersion++;
      case 'confirmation' || 'verification':
        if (details[isPickup ? 'collectedAt' : 'verifiedAt'] != null) break;
        if (code!['attemptsLeft'] == 0) {
          return error(409, 'CODE_BLOCKED', path);
        }
        if ((jsonDecode(request.body) as Json)['code'] != smsCode) {
          final left = (code['attemptsLeft'] as int) - 1;
          code['attemptsLeft'] = left;
          return error(409, left == 0 ? 'CODE_BLOCKED' : 'CODE_INVALID', path);
        }
        if (isPickup) {
          collect(id);
        } else {
          details
            ..['verifiedAt'] = _instant(now)
            ..['code'] = null;
        }
    }
    return json(isPickup ? pickup : dropOff);
  }

  /// One route, with a pickup and a drop-off for each remaining mission.
  http.Response _route(String? reference, String path) {
    final planned = missions.where(
      (m) => reference == null
          ? m['removedAt'] == null && m['completedAt'] == null
          : m['route']['reference'] == reference,
    );
    if (planned.isEmpty) return error(404, 'ROUTE_NOT_FOUND', path);

    final stops = <Json>[];
    for (final m in planned.where((m) => m['removedAt'] == null)) {
      for (final (type, point) in [
        ('PICKUP', 'pickup'),
        ('DROP_OFF', 'destination'),
      ]) {
        final completedAt = m['deliveryId'] != pickup['deliveryId']
            ? null
            : type == 'PICKUP'
            ? pickup['collectedAt']
            : dropOff['deliveredAt'];
        final waiting = stops.any((stop) => stop['completedAt'] == null);
        stops.add({
          'rank': stops.length + 1,
          'type': type,
          'status': completedAt != null
              ? 'COMPLETED'
              : waiting
              ? 'PENDING'
              : 'NEXT',
          'deliveryId': m['deliveryId'],
          'deliveryReference': m['reference'],
          'acknowledged': m['status'] == 'ACKNOWLEDGED',
          ...m[point] as Json,
          'estimatedArrivalAt': null,
          'completedAt': completedAt,
        });
      }
    }
    final completed = stops.where((s) => s['completedAt'] != null).length;
    final onBoard =
        pickup['collectedAt'] != null && dropOff['deliveredAt'] == null ? 1 : 0;
    return json({
      ...planned.first['route'] as Json,
      'version': routeVersion,
      'completedStops': completed,
      'totalStops': stops.length,
      'remainingDistanceKm': 4.2 * (stops.length - completed),
      'load': {
        'parcelCount': onBoard,
        'weightKg': onBoard * 2.5,
        'volumeM3': onBoard * 0.012,
      },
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
