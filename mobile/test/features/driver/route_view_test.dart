import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/driver/presentation/driver_labels.dart';
import 'package:mobile/features/driver/presentation/screens/driver_home_screen.dart';

import 'driver_fixtures.dart' as fixtures;
import 'simulated_driver_gateway.dart';

void main() {
  const otherId = 'b29b623c-8fa2-4bbd-9a18-d6f3af3ec422';
  late SimulatedDriverGateway gateway;
  late Json route;
  late DateTime estimate;

  Json stop(
    int rank,
    String type,
    String status,
    Json point, {
    String id = fixtures.deliveryId,
    String reference = 'LF-20270110-0042',
  }) => {
    'rank': rank,
    'type': type,
    'status': status,
    'deliveryId': id,
    'deliveryReference': reference,
    'acknowledged': true,
    ...point,
    'estimatedArrivalAt': null,
    'completedAt': status == 'COMPLETED' ? '2027-01-11T10:08:00Z' : null,
  };

  /// Two parcels on board and two drop-offs left, as in the SFD.
  Json rt038() => {
    'reference': 'RT-038',
    'date': '2027-01-11',
    'version': 5,
    'completedStops': 2,
    'totalStops': 4,
    'remainingDistanceKm': 21.04,
    'load': {'parcelCount': 2, 'weightKg': 6.5, 'volumeM3': 0.1},
    'stops': [
      stop(
        1,
        'PICKUP',
        'COMPLETED',
        fixtures.pickup,
        id: otherId,
        reference: 'LF-20270110-0041',
      ),
      stop(2, 'PICKUP', 'COMPLETED', fixtures.pickup),
      {
        ...stop(3, 'DROP_OFF', 'NEXT', fixtures.destination),
        'estimatedArrivalAt': utcInstant(estimate),
      },
      stop(
        4,
        'DROP_OFF',
        'PENDING',
        fixtures.destination,
        id: otherId,
        reference: 'LF-20270110-0041',
      ),
    ],
  };

  setUp(() {
    gateway = SimulatedDriverGateway();
    estimate = DateTime.now().toUtc().add(const Duration(hours: 1));
    route = rt038();
    gateway.intercept = (request) async =>
        request.url.path == '/api/drivers/me/route'
        ? SimulatedDriverGateway.json(route)
        : gateway.answer(request);
  });

  Future<void> tap(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  Future<void> openHome(WidgetTester tester) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        home: DriverHomeScreen(
          repository: gateway.repository(),
          profileCard: const Text('Profile card'),
          refreshCount: 0,
          onRefresh: () {},
          onSignOut: () {},
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  Future<void> openRoute(WidgetTester tester) async {
    await openHome(tester);
    await tap(tester, find.text('Route'));
  }

  void goOffline() =>
      gateway.intercept = (_) => throw http.ClientException('refused');

  testWidgets('Shows the progress and the stops in the order of the server', (
    tester,
  ) async {
    await openRoute(tester);
    expect(find.text('RT-038 · 11 Jan 2027'), findsOneWidget);
    expect(find.text('2 of 4 stops completed'), findsOneWidget);
    expect(find.text('21 km left'), findsOneWidget);
    final lines = tester
        .widgetList<Text>(find.textContaining(' · #LF-'))
        .map((text) => text.data);
    expect(lines, [
      'Pickup · #LF-20270110-0041',
      'Pickup · #LF-20270110-0042',
      'Drop-off · #LF-20270110-0042',
      'Drop-off · #LF-20270110-0041',
    ]);
    expect(
      find.text(clockLabel(DateTime.utc(2027, 1, 11, 10, 8))),
      findsNWidgets(2),
    );
    expect(find.text('ETA ${clockLabel(estimate)}'), findsOneWidget);
    expect(find.textContaining('offline'), findsNothing);
  });

  testWidgets('Only the next stop has an action', (tester) async {
    await openRoute(tester);
    expect(find.text('Next stop'), findsOneWidget);
    expect(find.text('View stop'), findsOneWidget);
    await tap(tester, find.text('View stop'));
    expect(find.text('New assignment'), findsOneWidget);
    expect(find.text('#LF-20270110-0042'), findsOneWidget);
    await tap(tester, find.byType(BackButton));
    expect(find.text('2 of 4 stops completed'), findsOneWidget);
  });

  testWidgets('An estimate that has passed is removed', (tester) async {
    estimate = DateTime.now().toUtc().subtract(const Duration(minutes: 1));
    route = rt038();
    await openRoute(tester);
    expect(find.text('View stop'), findsOneWidget);
    expect(find.textContaining('ETA'), findsNothing);
  });

  testWidgets('Without network, the last route is dated and read only', (
    tester,
  ) async {
    await openRoute(tester);
    final online = gateway.intercept;
    goOffline();
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.text("You're offline"), findsOneWidget);
    expect(find.textContaining('Last updated at '), findsOneWidget);
    expect(find.text('2 of 4 stops completed'), findsOneWidget);
    expect(find.text('Next stop'), findsOneWidget);
    expect(find.text('View stop'), findsNothing);
    expect(find.textContaining('ETA'), findsNothing);

    // Still readable after a change of tab.
    await tap(tester, find.text('Home'));
    await tap(tester, find.text('Route'));
    expect(find.text("You're offline"), findsOneWidget);
    expect(find.text('2 of 4 stops completed'), findsOneWidget);

    gateway.intercept = online;
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.text("You're offline"), findsNothing);
    expect(find.text('View stop'), findsOneWidget);
  });

  testWidgets('A route loaded on Home is readable offline', (tester) async {
    await openHome(tester);
    goOffline();
    await tap(tester, find.text('Route'));
    expect(find.text("You're offline"), findsOneWidget);
    expect(find.text('RT-038 · 11 Jan 2027'), findsOneWidget);
  });

  testWidgets('A server error is not shown as a lost network', (tester) async {
    await openRoute(tester);
    gateway.intercept = (_) async => http.Response('', 503);
    await tap(tester, find.byTooltip('Refresh'));
    expect(find.text('Could not refresh'), findsOneWidget);
    expect(find.text("You're offline"), findsNothing);
    expect(find.text('View stop'), findsNothing);
  });

  testWidgets('Without any saved route, the failure can be retried', (
    tester,
  ) async {
    final online = gateway.intercept;
    goOffline();
    await openRoute(tester);
    expect(find.textContaining('Unable to reach the server.'), findsOneWidget);
    gateway.intercept = online;
    await tap(tester, find.text('Retry'));
    expect(find.text('2 of 4 stops completed'), findsOneWidget);
  });

  testWidgets('A lost access removes the saved route', (tester) async {
    await openRoute(tester);
    gateway.intercept = (_) async => http.Response('', 403);
    await tap(tester, find.byTooltip('Refresh'));
    expect(find.textContaining('cannot access the driver space'), findsOne);
    expect(find.textContaining('RT-038'), findsNothing);
  });

  testWidgets('The route of a later mission does not replace the current one', (
    tester,
  ) async {
    gateway.missions.single
      ..['route'] = {'reference': 'RT-047', 'date': '2027-01-12'}
      ..['status'] = 'ACKNOWLEDGED'
      ..['acknowledgedAt'] = '2027-01-10T12:03:00Z';
    await openHome(tester);
    await tap(tester, find.text('#LF-20270110-0042'));
    await tap(tester, find.text('View route'));
    expect(find.text('RT-047 · 12 Jan 2027'), findsOneWidget);
    expect(find.text('0 of 2 stops completed'), findsOneWidget);

    await tap(tester, find.text('Route'));
    expect(find.text('RT-038 · 11 Jan 2027'), findsOneWidget);
  });

  testWidgets('A slow answer never replaces the route asked for later', (
    tester,
  ) async {
    gateway.missions.single['route'] = {
      'reference': 'RT-047',
      'date': '2027-01-12',
    };
    gateway.missions.single['status'] = 'COMPLETED';
    gateway.missions.single['completedAt'] = '2027-01-12T10:00:00Z';
    final slow = Completer<http.Response>();
    await openHome(tester);
    await tap(tester, find.text('#LF-20270110-0042'));
    gateway.intercept = (request) =>
        request.url.path.endsWith('/routes/RT-047') ? slow.future : null;
    final link = find.text('View route');
    await tester.ensureVisible(link);
    await tester.tap(link);
    await tester.pump();
    gateway.intercept = (request) async => SimulatedDriverGateway.json(route);
    await tap(tester, find.text('Route'));
    slow.complete(http.Response('', 503));
    await tester.pumpAndSettle();
    expect(find.text('RT-038 · 11 Jan 2027'), findsOneWidget);
    expect(find.text('Could not refresh'), findsNothing);
  });

  testWidgets('A finished, an empty and a missing route have no action', (
    tester,
  ) async {
    route = {
      ...route,
      'completedStops': 1,
      'totalStops': 1,
      'remainingDistanceKm': 0,
      'stops': [stop(1, 'RETURN', 'COMPLETED', fixtures.pickup)],
    };
    await openRoute(tester);
    expect(find.text('1 of 1 stops completed'), findsOneWidget);
    expect(find.text('Return to sender · #LF-20270110-0042'), findsOneWidget);
    expect(find.textContaining('km left'), findsNothing);
    expect(find.text('View stop'), findsNothing);

    route = {...route, 'completedStops': 0, 'totalStops': 0, 'stops': []};
    await tap(tester, find.byTooltip('Refresh'));
    expect(find.text('No stops left on this route.'), findsOneWidget);

    gateway
      ..intercept = null
      ..missions.clear();
    await tap(tester, find.byTooltip('Refresh'));
    expect(find.textContaining('No route is planned.'), findsOneWidget);
    expect(find.textContaining('RT-038'), findsNothing);
  });

  testWidgets('A stop that cannot be read keeps the route on screen', (
    tester,
  ) async {
    await openRoute(tester);
    goOffline();
    await tap(tester, find.text('View stop'));
    expect(find.textContaining('Unable to reach the server.'), findsOneWidget);
    expect(find.text('My route'), findsOneWidget);
  });

  testWidgets('A delivery already started is shown in progress', (
    tester,
  ) async {
    gateway.missions.single
      ..['status'] = 'ACKNOWLEDGED'
      ..['acknowledgedAt'] = '2027-01-10T12:03:00Z'
      ..['pickupStartedAt'] = '2027-01-11T09:51:00Z';
    await openRoute(tester);
    await tap(tester, find.text('Home'));
    await tap(tester, find.text('#LF-20270110-0042').last);
    expect(find.text('This delivery is in progress.'), findsOneWidget);
    expect(find.text('In progress'), findsOneWidget);
    expect(find.text('Pickup has not started.'), findsNothing);
  });

  testWidgets('Fits a narrow screen with a large text', (tester) async {
    tester.view
      ..physicalSize = const Size(320, 640)
      ..devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    await openRoute(tester);
    expect(tester.takeException(), isNull);
    goOffline();
    await tap(tester, find.byTooltip('Refresh'));
    expect(tester.takeException(), isNull);
  });
}
