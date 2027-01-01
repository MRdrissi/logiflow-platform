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
  Json parcelReturn = {...fixtures.returnStep};

  /// Newest first.
  final incidents = <Json>[];

  /// Section 6.21, as read by the signed-in driver. Null without a transfer.
  Json? transfer;

  /// Sections 6.25 of the Driver Service and 6.10 of the Delivery Service.
  final history = <Json>[];
  final historyDetails = <String, Json>{};
  final steps = <String, List<Json>>{};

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

  /// The next step of the latest incident, decided by the system.
  void decide(
    String type, {
    String? driver,
    int? attempt,
    DateTime? nextAttemptAt,
  }) {
    final names = driver?.split(' ');
    (incidents.first['timeline'] as List).add({
      'type': type,
      'occurredAt': _instant(now),
      'deliveryId': fixtures.deliveryId,
      'driver': names == null
          ? null
          : {
              'driverId': '7c9e6679-7425-40de-944b-e07fc1f90ae7',
              'firstName': names.first,
              'lastName': names.last,
            },
      'attempt': attempt,
      'nextAttemptAt': nextAttemptAt == null ? null : _instant(nextAttemptAt),
    });
  }

  /// The parcel can no longer be handed over.
  void requireReturn(String deliveryId) {
    _find(deliveryId)!
      ..['returnRequiredAt'] = _instant(now)
      ..['nextAttemptAt'] = null;
    parcelReturn['requiredAt'] = _instant(now);
    routeVersion++;
  }

  /// The vehicle of Omar broke down: Youssef will receive his parcel, after the
  /// stops already started.
  void receiveFromOmar() {
    missions.insert(pickup['collectedAt'] == null ? 0 : missions.length, {
      ...fixtures.mission,
      'deliveryId': fixtures.transferredId,
      'reference': 'LF-20270110-0077',
      'status': 'INCOMING',
      'pickup': {
        ...fixtures.pickup,
        'address': {
          ...fixtures.pickup['address'] as Json,
          'street': 'Meeting point INC-014',
        },
      },
      'assignedAt': _instant(now),
    });
    transfer = {
      ...fixtures.transfer,
      'deliveryId': fixtures.transferredId,
      'deliveryReference': 'LF-20270110-0077',
      'role': 'RECEIVER',
      'openedAt': _instant(now),
    };
    routeVersion++;
  }

  void handOver() {
    transfer!
      ..['status'] = 'AWAITING_RECEIPT'
      ..['handedOverAt'] = _instant(now);
  }

  /// The delivery service has recorded the receipt.
  void resume({required DateTime arrival, int delay = 0}) {
    transfer!['resumedAt'] = _instant(now);
    steps[transfer!['deliveryId'] as String] = [
      {
        'type': 'DeliveryResumed',
        'status': 'IN_TRANSIT',
        'version': 7,
        'occurredAt': _instant(now),
        'estimatedArrivalAt': _instant(arrival),
        'delayMinutes': delay,
      },
    ];
  }

  bool get _awaitsUpdate => missions.any(
    (m) => m['status'] == 'INCOMING' && m['acknowledgedAt'] == null,
  );

  http.Response _confirm(String id, String path, {required bool receipt}) {
    final current = transfer;
    if (current == null ||
        current['deliveryId'] != id ||
        (current['role'] == 'RECEIVER') != receipt) {
      return error(404, 'TRANSFER_NOT_FOUND', path);
    }
    if (!receipt) {
      if (current['to'] == null) {
        return error(409, 'TRANSFER_WITHOUT_RECEIVER', path);
      }
      if (current['handedOverAt'] == null) handOver();
      return json(current);
    }
    if (current['receivedAt'] != null) return json(current);
    if (current['handedOverAt'] == null) {
      return error(409, 'HANDOVER_NOT_CONFIRMED', path);
    }
    if (_awaitsUpdate) {
      return error(409, 'ROUTE_UPDATE_NOT_ACKNOWLEDGED', path);
    }
    current
      ..['status'] = 'COMPLETED'
      ..['receivedAt'] = _instant(now);
    _find(id)!['status'] = 'ACKNOWLEDGED';
    setAvailability('BUSY');
    routeVersion++;
    return json(current);
  }

  http.Response _history(http.Request request) {
    final query = request.url.queryParameters;
    final size = int.parse(query['size']!);
    final page = int.parse(query['page']!);
    bool matches(Json entry) {
      final day = (entry['endedAt'] as String).substring(0, 10);
      return (entry['reference'] as String).toLowerCase().contains(
            (query['search'] ?? '').toLowerCase(),
          ) &&
          day.compareTo(query['from'] ?? '') >= 0 &&
          day.compareTo(query['to'] ?? '9999') <= 0 &&
          (query['outcome'] ?? entry['outcome']) == entry['outcome'];
    }

    final found = history.where(matches).toList();
    return json({
      'content': found.skip(page * size).take(size).toList(),
      'page': page,
      'size': size,
      'totalElements': found.length,
      'totalPages': (found.length / size).ceil(),
    });
  }

  void acceptReturn(String deliveryId) {
    _find(deliveryId)!['returnStartedAt'] = _instant(now);
    parcelReturn['startedAt'] = _instant(now);
  }

  http.Response _report(http.Request request) {
    final path = request.url.path;
    final body = jsonDecode(request.body) as Json;
    final key = request.headers['Idempotency-Key']!;
    final saved = incidents.where((i) => i['id'] == key).firstOrNull;
    if (saved != null) return json(saved, 201);
    final open = missions.where(
      (m) => m['completedAt'] == null && m['removedAt'] == null,
    );
    final concerned = body['deliveryId'] == null
        ? open.toList()
        : open.where((m) => m['deliveryId'] == body['deliveryId']).toList();
    if (concerned.isEmpty) return error(409, 'MISSION_COMPLETED', path);
    final breakdown = body['reason'] == 'VEHICLE_BREAKDOWN';
    final incident = {
      'id': key,
      'reference': 'INC-${14 + incidents.length}',
      'scope': body['scope'],
      'reason': body['reason'],
      'description': body['description'],
      'reportedBy': {
        'driverId': driver!['id'],
        'firstName': driver!['firstName'],
        'lastName': driver!['lastName'],
      },
      'route': {
        'id': '9f4e2b7c-6d1a-4c38-8b05-7e3f2a1d0c94',
        'reference': 'RT-038',
      },
      'position': body['position'],
      'reportedAt': _instant(now),
      'operations': [
        for (final m in concerned)
          {
            'deliveryId': m['deliveryId'],
            'deliveryReference': m['reference'],
            'parcelOnBoard':
                m['deliveryId'] == pickup['deliveryId'] &&
                pickup['collectedAt'] != null,
          },
      ],
      'timeline': <Json>[
        {
          'type': 'REPORTED',
          'occurredAt': _instant(now),
          'deliveryId': null,
          'driver': null,
          'attempt': null,
          'nextAttemptAt': null,
        },
      ],
    };
    incidents.insert(0, incident);
    if (breakdown) setAvailability('OFFLINE');
    return json(incident, 201);
  }

  http.Response _incidents(http.Request request) {
    final query = request.url.queryParameters;
    final size = int.parse(query['size'] ?? '20');
    final found = incidents
        .where(
          (i) =>
              query['deliveryId'] == null ||
              (i['operations'] as List).any(
                (o) => o['deliveryId'] == query['deliveryId'],
              ),
        )
        .toList();
    return json({
      'content': found.take(size).toList(),
      'page': 0,
      'size': size,
      'totalElements': found.length,
      'totalPages': (found.length / size).ceil(),
    });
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
      r'^/api/deliveries/([^/]+)/(pickup|drop-off|return)(?:/(\w+))?$',
    ).firstMatch(path);
    if (step != null) {
      return _stopStep(
        request,
        step.group(1)!,
        step.group(3),
        type: step.group(2)!,
      );
    }
    final own = RegExp(r'^/api/deliveries/([^/]+)/driver-history$')
        .firstMatch(path)
        ?.group(1);
    if (own != null) {
      final events = steps[own];
      return events == null
          ? error(404, 'DELIVERY_NOT_FOUND', path)
          : json({'deliveryId': own, 'events': events});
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
      ('POST', ['missions', final id, 'start-return']) => _startReturn(
        id,
        path,
      ),
      ('POST', ['incidents']) => _report(request),
      ('GET', ['incidents']) => _incidents(request),
      ('GET', ['incidents', final id]) => switch (incidents
          .where((i) => i['id'] == id)
          .firstOrNull) {
        null => error(404, 'INCIDENT_NOT_FOUND', path),
        final incident => json(incident),
      },
      ('GET', ['transfers']) => json([
        if (transfer != null && transfer!['receivedAt'] == null) transfer!,
      ]),
      ('POST', ['transfers', final id, 'confirm-handover']) => _confirm(
        id,
        path,
        receipt: false,
      ),
      ('POST', ['transfers', final id, 'confirm-receipt']) => _confirm(
        id,
        path,
        receipt: true,
      ),
      ('GET', ['history']) => _history(request),
      ('GET', ['history', final id]) => switch (historyDetails[id]) {
        null => error(404, 'MISSION_NOT_FOUND', path),
        final details => json(details),
      },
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
    // The update of a route. The mission waits for the receipt.
    if (mission['status'] == 'INCOMING') {
      mission['acknowledgedAt'] ??= _instant(now);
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
    if (_awaitsUpdate) {
      return error(409, 'ROUTE_UPDATE_NOT_ACKNOWLEDGED', path);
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

  http.Response _startReturn(String id, String path) {
    final mission = _find(id)!;
    final next = mission['nextAttemptAt'] as String?;
    if (next != null && now.isBefore(DateTime.parse(next))) {
      return error(409, 'NEXT_ATTEMPT_TOO_EARLY', path);
    }
    mission['returnRequestedAt'] ??= _instant(now);
    final answer = json(mission);
    if (acceptsDepartures) acceptReturn(id);
    return answer;
  }

  http.Response _stopStep(
    http.Request request,
    String id,
    String? step, {
    required String type,
  }) {
    final path = request.url.path;
    final isPickup = type == 'pickup';
    final isReturn = type == 'return';
    final mission = _find(id);
    if (mission == null || mission['removedAt'] != null) {
      return error(404, 'DELIVERY_NOT_FOUND', path);
    }
    if (!isPickup && isReturn == (mission['returnRequiredAt'] == null)) {
      return error(409, 'INVALID_DELIVERY_STATE', path);
    }
    final details = switch (type) {
      'pickup' => pickup,
      'return' => parcelReturn,
      _ => dropOff,
    };
    final code = details['code'] as Json?;
    switch (step) {
      case null:
        return json(details);
      case 'arrival':
        final prefix = switch (type) {
          'pickup' => 'pickup',
          'return' => 'return',
          _ => 'dropOff',
        };
        if (mission['${prefix}StartedAt'] == null) {
          return error(409, 'INVALID_DELIVERY_STATE', path);
        }
        if (details['arrivedAt'] == null) {
          details['arrivedAt'] = _instant(now);
          mission['${prefix}ReachedAt'] = _instant(now);
          _sendCode(details);
        }
      case 'code':
        if (now.isBefore(DateTime.parse(code!['resendAt'] as String))) {
          return error(409, 'CODE_RESEND_TOO_SOON', path);
        }
        _sendCode(details, resendsLeft: (code['resendsLeft'] as int) - 1);
      case 'confirmation' when !isPickup && !isReturn:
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
        final end = isPickup
            ? 'collectedAt'
            : isReturn
            ? 'returnedAt'
            : 'verifiedAt';
        if (details[end] != null) break;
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
        } else if (isReturn) {
          details
            ..['status'] = 'FAILED'
            ..['returnedAt'] = _instant(now)
            ..['contact'] = null
            ..['code'] = null;
          failMission(id);
          setAvailability('AVAILABLE');
          routeVersion++;
        } else {
          details
            ..['verifiedAt'] = _instant(now)
            ..['code'] = null;
        }
    }
    return json(isPickup ? pickup : details);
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
        if (m['returnRequiredAt'] == null)
          ('DROP_OFF', 'destination')
        else
          ('RETURN', 'pickup'),
      ]) {
        final completedAt = m['deliveryId'] != pickup['deliveryId']
            ? (type == 'PICKUP' && m['deliveryId'] == transfer?['deliveryId']
                  ? transfer!['receivedAt']
                  : null)
            : type == 'PICKUP'
            ? pickup['collectedAt']
            : type == 'RETURN'
            ? parcelReturn['returnedAt']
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
          'acknowledged': m['acknowledgedAt'] != null,
          ...m[point] as Json,
          // Like the server: a return can be done until the end of the day.
          if (type == 'RETURN')
            'timeWindow': {
              'startAt': m['returnRequiredAt'],
              'endAt': DateTime.parse(m['returnRequiredAt'] as String)
                  .add(const Duration(hours: 5, minutes: 12))
                  .toIso8601String(),
            },
          'estimatedArrivalAt': null,
          'completedAt': completedAt,
        });
      }
    }
    final completed = stops.where((s) => s['completedAt'] != null).length;
    final onBoard =
        pickup['collectedAt'] != null &&
            dropOff['deliveredAt'] == null &&
            parcelReturn['returnedAt'] == null
        ? 1
        : 0;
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
