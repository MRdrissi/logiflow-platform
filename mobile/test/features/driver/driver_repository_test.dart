import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:mobile/core/config/app_config.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/driver/data/driver_api_service.dart';
import 'package:mobile/features/driver/data/driver_repository.dart';
import 'package:mobile/features/driver/domain/driver.dart';
import 'package:mobile/features/driver/domain/driver_route.dart';
import 'package:mobile/features/driver/domain/mission.dart';
import 'package:mobile/features/driver/presentation/driver_labels.dart';

import 'driver_fixtures.dart' as fixtures;
import 'simulated_driver_gateway.dart';

Matcher fails(DriverFailure kind) =>
    throwsA(isA<DriverException>().having((e) => e.failure, 'failure', kind));

void main() {
  const base = '/api/drivers/me';
  const id = fixtures.deliveryId;
  late SimulatedDriverGateway gateway;
  late DriverRepository repository;
  late int renewals;

  setUp(() {
    gateway = SimulatedDriverGateway();
    renewals = 0;
    final client = ApiClient(
      client: gateway.client,
      accessToken: () => 'original',
      renewAccessToken: () async {
        renewals++;
        return 'renewed';
      },
      timeout: const Duration(milliseconds: 50),
    );
    addTearDown(client.close);
    repository = DriverRepository(DriverApiService(client));
  });

  void answer(Object body, [int status = 200]) =>
      gateway.intercept = (_) async =>
          SimulatedDriverGateway.json(body, status);

  test('Reads the profile, the depot and the vehicle', () async {
    final driver = await repository.profile();
    final request = gateway.requests.single;
    expect(request.method, 'GET');
    expect(request.url.toString(), '${AppConfig.apiBaseUrl}$base');
    expect(request.headers['Authorization'], 'Bearer original');
    expect(driver.firstName, 'Youssef');
    expect(driver.depot.name, 'Salé depot');
    expect(driver.vehicle.registrationNumber, '41235-A-1');
    expect(driver.vehicle.maxWeightKg, 500);
    expect(driver.vehicle.maxVolumeM3, 3);
    expect(driver.accountStatus, DriverAccountStatus.active);
    expect(driver.availability, DriverAvailability.offline);
    expect(driver.shiftStartedAt, isNull);
  });

  test(
    'Starts and ends the shift, and a repeated start keeps its time',
    () async {
      final started = await repository.startShift();
      expect(started.availability, DriverAvailability.available);
      expect(started.shiftStartedAt, DateTime.utc(2027, 1, 10, 12, 3));

      gateway.now = DateTime.utc(2027, 1, 10, 13);
      final repeated = await repository.startShift();
      expect(repeated.shiftStartedAt, started.shiftStartedAt);
      expect(repeated.version, started.version);

      final ended = await repository.endShift();
      expect(ended.availability, DriverAvailability.offline);
      expect(ended.shiftStartedAt, isNull);

      expect(gateway.requests.map((r) => r.url.path), [
        '$base/shift/start',
        '$base/shift/start',
        '$base/shift/end',
      ]);
      for (final request in gateway.requests) {
        expect(request.method, 'POST');
        expect(request.body, isEmpty);
      }
    },
  );

  test('Types the shift refusals of the server', () async {
    gateway.setAvailability('BUSY');
    await expectLater(repository.endShift(), fails(DriverFailure.driverBusy));
    gateway
      ..setAvailability('OFFLINE')
      ..driver = {...gateway.driver!, 'accountStatus': 'SUSPENDED'};
    await expectLater(
      repository.startShift(),
      fails(DriverFailure.accountSuspended),
    );
    gateway.intercept = (_) async =>
        http.Response('{"code":"PARCELS_AWAITING_TRANSFER"}', 409);
    await expectLater(
      repository.startShift(),
      fails(DriverFailure.parcelsAwaitingTransfer),
    );
  });

  test('Reads a parcel to receive from another driver', () async {
    gateway.missions.single['status'] = 'INCOMING';
    final mission = await repository.mission(id);
    expect(mission.status, MissionStatus.incoming);
    expect(mission.canAcknowledge, isFalse);
    expect(mission.isRemoved, isFalse);
  });

  test('Reads the missions with their windows, route and parcel', () async {
    final mission = (await repository.missions()).single;
    expect(gateway.requests.single.url.path, '$base/missions');
    expect(mission.deliveryId, id);
    expect(mission.reference, 'LF-20270110-0042');
    expect(mission.status, MissionStatus.assigned);
    expect(mission.canAcknowledge, isTrue);
    expect(mission.routeReference, 'RT-038');
    expect(mission.routeDate, DateTime.utc(2027, 1, 11));
    expect(mission.pickup.address.city, 'Rabat');
    expect(mission.destination.address.city, 'Salé');
    expect(mission.destination.address.postalCode, isNull);
    expect(mission.pickup.timeWindow.startAt, DateTime.utc(2027, 1, 11, 9, 45));
    expect(mission.parcel.category, ParcelCategory.documents);
    expect(mission.parcel.weightKg, 0.5);
    expect(mission.parcel.fragile, isFalse);
  });

  test('Reads a past mission and a past route with the cities only', () {
    Json cityOnly(Json point) => {
      ...point,
      'address': {
        ...point['address'] as Json,
        for (final field in ['street', 'postalCode', 'latitude', 'longitude'])
          field: null,
      },
    };
    final mission = Mission.fromJson({
      ...fixtures.mission,
      'pickup': cityOnly(fixtures.pickup),
      'destination': cityOnly(fixtures.destination),
    });
    expect(addressLabel(mission.pickup.address), 'Rabat');
    expect(addressLabel(mission.destination.address), 'Salé');

    final route = DriverRoute.fromJson({
      ...fixtures.startedRoute,
      'stops': [
        for (final stop in fixtures.startedRoute['stops'] as List)
          cityOnly(stop as Json),
      ],
    });
    expect(route.stops.first.address.street, isEmpty);
  });

  test('An empty mission list is not an error', () async {
    gateway.missions.clear();
    expect(await repository.missions(), isEmpty);
  });

  test('Acknowledges once and keeps the first time', () async {
    final first = await repository.acknowledge(id);
    expect(first.status, MissionStatus.acknowledged);
    expect(first.canAcknowledge, isFalse);
    expect(first.acknowledgedAt, DateTime.utc(2027, 1, 10, 12, 3));

    gateway.now = DateTime.utc(2027, 1, 10, 13);
    final second = await repository.acknowledge(id);
    expect(second.acknowledgedAt, first.acknowledgedAt);
    expect((await repository.mission(id)).acknowledgedAt, first.acknowledgedAt);

    final request = gateway.requests.first;
    expect(request.method, 'POST');
    expect(request.url.path, '$base/missions/$id/acknowledge');
    expect(request.body, isEmpty);
  });

  test('A lost acknowledgement response can be repeated safely', () async {
    final lost = Completer<http.Response>();
    gateway.intercept = (_) => lost.future;
    await expectLater(repository.acknowledge(id), fails(DriverFailure.network));
    gateway.intercept = null;
    expect(
      (await repository.acknowledge(id)).status,
      MissionStatus.acknowledged,
    );
  });

  test('A removed mission stays readable but cannot be acknowledged', () async {
    for (final (code, status) in [
      ('CANCELLED', MissionStatus.cancelled),
      ('REASSIGNED', MissionStatus.reassigned),
    ]) {
      gateway.missions.single.addAll(fixtures.mission);
      await repository.acknowledge(id);
      gateway.removeMission(id, status: code);

      await expectLater(
        repository.acknowledge(id),
        fails(DriverFailure.missionRemoved),
      );
      final mission = await repository.mission(id);
      expect(mission.status, status);
      expect(mission.isRemoved, isTrue);
      expect(mission.canAcknowledge, isFalse);
      expect(mission.removedAt, isNotNull);
      expect(mission.acknowledgedAt, isNotNull);
    }
  });

  test('Reads the route and follows the removal of a mission', () async {
    final route = (await repository.currentRoute())!;
    expect(route.reference, 'RT-038');
    expect(route.date, DateTime.utc(2027, 1, 11));
    expect(route.stops.map((s) => s.type), [StopType.pickup, StopType.dropOff]);
    expect(route.nextStop!.rank, 1);
    expect(route.nextStop!.acknowledged, isFalse);

    gateway.removeMission(id);
    expect(await repository.currentRoute(), isNull);
    final updated = await repository.route('RT-038');
    expect(gateway.requests.last.url.path, '$base/routes/RT-038');
    expect(updated.version, greaterThan(route.version));
    expect(updated.stops, isEmpty);
    expect(updated.nextStop, isNull);
  });

  test('Reads the progress and the load of a started route', () async {
    answer(fixtures.startedRoute);
    final route = await repository.route('RT-038');
    expect((route.completedStops, route.totalStops), (1, 2));
    expect(route.remainingDistanceKm, 8.4);
    expect(route.load.parcelCount, 1);
    expect(route.load.weightKg, 0.5);
    expect(route.nextStop!.type, StopType.dropOff);
    expect(
      route.nextStop!.estimatedArrivalAt,
      DateTime.utc(2027, 1, 11, 10, 58),
    );
    expect(route.stops.first.completedAt, DateTime.utc(2027, 1, 11, 10, 8));
  });

  test('Reads each step of a pickup, without the value of the code', () async {
    await repository.startShift();
    await repository.acknowledge(id);
    final before = await repository.pickup(id);
    expect(before.status, DeliveryStatus.scheduled);
    expect(before.contact!.phoneNumber, '+212600000001');
    expect((before.arrivedAt, before.code), (null, null));

    gateway.acceptsDepartures = false;
    expect((await repository.startPickup(id)).awaitsDeparture, isTrue);
    gateway.acceptDeparture(id);
    expect((await repository.mission(id)).awaitsDeparture, isFalse);

    final arrived = await repository.arriveAtPickup(id);
    expect(arrived.code!.attemptsLeft, 3);
    expect(
      arrived.code!.expiresAt.difference(arrived.arrivedAt!),
      const Duration(minutes: 10),
    );
    await expectLater(
      repository.confirmPickup(id, '000000'),
      fails(DriverFailure.codeInvalid),
    );
    final collected = await repository.confirmPickup(id, '482913');
    expect(collected.status, DeliveryStatus.inTransit);
    expect((collected.contact, collected.code), (null, null));
    expect((await repository.currentRoute())!.load.parcelCount, 1);
  });

  test('Reads each step of a drop-off, up to the handover', () async {
    final gateway = SimulatedDriverGateway()
      ..now = DateTime.now().toUtc()
      ..acceptsDepartures = false
      ..collect(id);
    final repository = gateway.repository();
    final before = await repository.dropOff(id);
    expect((before.startedAt, before.code), (null, null));
    expect(before.contact!.fullName, 'Salma Test');

    final requested = await repository.startDropOff(id);
    expect(requested.dropOffRequestedAt, isNotNull);
    expect(requested.dropOffStartedAt, isNull);
    gateway.acceptDropOff(id);
    expect((await repository.arriveAtDropOff(id)).code!.attemptsLeft, 3);
    await expectLater(
      repository.confirmDropOff(id),
      fails(DriverFailure.stepChanged),
    );
    final verified = await repository.verifyRecipient(id, '482913');
    expect(verified.status, DeliveryStatus.inTransit);
    expect((verified.deliveredAt, verified.code), (null, null));
    final delivered = await repository.confirmDropOff(id);
    expect(delivered.status, DeliveryStatus.delivered);
    expect(delivered.contact, isNull);
    expect(await repository.currentRoute(), isNull);
  });

  test('Types the refusals of a pickup', () async {
    for (final (status, code, failure) in [
      (404, 'DELIVERY_NOT_FOUND', DriverFailure.missionNotFound),
      (409, 'MISSION_NOT_ACKNOWLEDGED', DriverFailure.missionNotAcknowledged),
      (409, 'STOP_NOT_NEXT', DriverFailure.stopNotNext),
      (409, 'ROUTE_NOT_STARTED', DriverFailure.routeNotStarted),
      (409, 'NEXT_ATTEMPT_TOO_EARLY', DriverFailure.nextAttemptTooEarly),
      (409, 'DRIVER_OFFLINE', DriverFailure.driverOffline),
      (409, 'DELIVERY_INTERRUPTED', DriverFailure.deliveryInterrupted),
      (409, 'INVALID_DELIVERY_STATE', DriverFailure.stepChanged),
      (409, 'VERSION_CONFLICT', DriverFailure.stepChanged),
      (409, 'CODE_ALREADY_USED', DriverFailure.stepChanged),
      (409, 'CODE_EXPIRED', DriverFailure.codeExpired),
      (409, 'CODE_BLOCKED', DriverFailure.codeBlocked),
      (409, 'CODE_RESEND_TOO_SOON', DriverFailure.codeResendTooSoon),
      (409, 'CODE_RESEND_LIMIT_REACHED', DriverFailure.codeResendLimitReached),
    ]) {
      answer({'status': status, 'code': code}, status);
      await expectLater(repository.pickup(id), fails(failure));
    }
  });

  test('An unknown route or mission and a missing profile are typed', () async {
    const unknown = 'b18a512b-7f91-44ac-8f07-c5e29e2db311';
    await expectLater(
      repository.mission(unknown),
      fails(DriverFailure.missionNotFound),
    );
    await expectLater(
      repository.route('RT-999'),
      fails(DriverFailure.routeNotFound),
    );
    gateway.driver = null;
    for (final call in [
      repository.profile,
      repository.startShift,
      repository.missions,
      repository.currentRoute,
    ]) {
      await expectLater(call(), fails(DriverFailure.profileNotFound));
    }
  });

  test('Rejects an invalid identifier without calling the Gateway', () async {
    for (final call in [
      () => repository.mission('../me'),
      () => repository.acknowledge(''),
      () => repository.route('../missions'),
      () => repository.route(''),
    ]) {
      await expectLater(call(), fails(DriverFailure.validation));
    }
    expect(gateway.requests, isEmpty);
  });

  test('Types the shared errors', () async {
    for (final (status, failure) in [
      (400, DriverFailure.validation),
      (401, DriverFailure.unauthorized),
      (403, DriverFailure.forbidden),
      // Without a service code, a 404 comes from the Gateway.
      (404, DriverFailure.unavailable),
      (500, DriverFailure.unavailable),
      (503, DriverFailure.unavailable),
    ]) {
      answer({'status': status, 'code': 'OTHER'}, status);
      await expectLater(repository.missions(), fails(failure));
    }
    gateway.intercept = (_) => throw http.ClientException('refused');
    await expectLater(repository.missions(), fails(DriverFailure.network));
  });

  test('Renews an expired token and replays the acknowledgement', () async {
    gateway.intercept = (request) =>
        request.headers['Authorization'] == 'Bearer original'
        ? Future.value(http.Response('', 401))
        : null;
    final mission = await repository.acknowledge(id);
    expect(mission.status, MissionStatus.acknowledged);
    expect(renewals, 1);
    expect(gateway.requests.map((r) => r.method), ['POST', 'POST']);
  });

  group('Refuses an inconsistent response', () {
    Future<void> refused(Object body, Future<Object?> Function() call) async {
      answer(body);
      await expectLater(call(), fails(DriverFailure.invalidResponse));
    }

    test('for a driver', () async {
      const driver = fixtures.driver;
      await refused([driver], repository.profile);
      await refused({...driver, 'vehicle': null}, repository.profile);
      await refused({...driver, 'availability': 'LOST'}, repository.profile);
      await refused({
        ...driver,
        'availability': 'AVAILABLE',
      }, repository.profile);
      // The shift did not start, although the server answered 200.
      await refused(driver, repository.startShift);
    });

    test('for a mission', () async {
      const mission = fixtures.mission;
      await refused(mission, repository.missions);
      await refused(['mission'], repository.missions);
      await refused([
        {...mission, 'status': 'CANCELLED'},
      ], repository.missions);
      await refused([
        {...mission, 'status': 'ACKNOWLEDGED'},
      ], repository.missions);
      await refused([
        {
          ...mission,
          'route': {'reference': 'RT-038', 'date': '11/01/2027'},
        },
      ], repository.missions);
      await refused(mission, () => repository.acknowledge(id));
      await refused(
        mission,
        () => repository.mission('b18a512b-7f91-44ac-8f07-c5e29e2db311'),
      );
    });

    test('for a route', () async {
      const route = fixtures.startedRoute;
      final stops = route['stops'] as List;
      await refused({...route, 'totalStops': 3}, repository.currentRoute);
      await refused({...route, 'completedStops': 2}, repository.currentRoute);
      await refused({
        ...route,
        'stops': stops.reversed.toList(),
      }, repository.currentRoute);
      await refused(route, () => repository.route('RT-039'));
    });
  });
}
