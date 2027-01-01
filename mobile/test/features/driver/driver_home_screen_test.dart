import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/driver/presentation/driver_labels.dart';
import 'package:mobile/features/driver/presentation/screens/driver_home_screen.dart';

import 'driver_fixtures.dart' as fixtures;
import 'simulated_driver_gateway.dart';

void main() {
  late SimulatedDriverGateway gateway;
  late int signOuts;

  setUp(() {
    gateway = SimulatedDriverGateway()..missions.clear();
    signOuts = 0;
  });

  Future<void> open(WidgetTester tester) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        home: DriverHomeScreen(
          repository: gateway.repository(),
          profileCard: const Text('Profile card'),
          refreshCount: 0,
          onRefresh: () {},
          onSignOut: () => signOuts++,
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  int calls(String path) => gateway.requests
      .where((request) => request.url.path == '/api/drivers/me$path')
      .length;

  testWidgets('View A shows an offline driver, the vehicle and no assignment', (
    tester,
  ) async {
    tester.view
      ..physicalSize = const Size(390, 1200)
      ..devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await open(tester);
    expect(find.text('Hello, Youssef!'), findsOneWidget);
    expect(
      find.text('Salé depot · ${dayLabel(DateTime.now())}'),
      findsOneWidget,
    );
    expect(find.text('Offline'), findsOneWidget);
    expect(
      find.text('Start your shift to receive new assignments.'),
      findsOneWidget,
    );
    expect(find.text('Start shift'), findsOneWidget);
    expect(find.text('End shift'), findsNothing);
    expect(find.text('Renault Kangoo'), findsOneWidget);
    expect(find.text('41235-A-1'), findsOneWidget);
    expect(find.text('500 kg · 3 m³'), findsOneWidget);
    expect(find.text("You're off duty"), findsOneWidget);
    expect(find.text('New assignments are paused.'), findsOneWidget);
    expect(tester.getTopLeft(find.text('Hello, Youssef!')).dy, lessThan(80));
    expect(find.text('YT'), findsOneWidget);
    for (final tab in ['Home', 'Route', 'History']) {
      expect(find.text(tab), findsOneWidget);
    }
  });

  testWidgets('Starts the shift, shows view B, then ends it', (tester) async {
    gateway.now = DateTime.now().toUtc();
    await open(tester);
    await tap(tester, find.text('Start shift'));
    expect(find.text('Available'), findsOneWidget);
    expect(
      find.text(
        'Your shift started at ${clockLabel(gateway.now)}.\n'
        'You can receive new assignments.',
      ),
      findsOneWidget,
    );
    expect(find.text('No assignments yet'), findsOneWidget);
    expect(find.text("You'll be notified here."), findsOneWidget);

    await tap(tester, find.text('End shift'));
    expect(find.text('Offline'), findsOneWidget);
    expect(find.text('Start shift'), findsOneWidget);
    expect((calls('/shift/start'), calls('/shift/end')), (1, 1));
  });

  testWidgets('A shift from another day shows its date', (tester) async {
    gateway
      ..now = DateTime.utc(2025, 12, 11, 12)
      ..setAvailability('AVAILABLE');
    await open(tester);
    expect(
      find.textContaining('Your shift started on 11 Dec 2025 at '),
      findsOneWidget,
    );
  });

  testWidgets('Repeated taps send one command', (tester) async {
    await open(tester);
    final pending = Completer<http.Response>();
    gateway.intercept = (_) => pending.future;
    await tester.tap(find.text('Start shift'));
    await tester.pump();
    expect(find.text('Starting shift...'), findsOneWidget);
    await tester.tap(find.text('Starting shift...'));
    await tester.pump();
    expect(calls('/shift/start'), 1);
    pending.complete(
      SimulatedDriverGateway.json({
        ...fixtures.driver,
        'availability': 'AVAILABLE',
        'shiftStartedAt': '2027-01-10T08:00:00Z',
        'version': 2,
      }),
    );
    await tester.pumpAndSettle();
    expect(find.text('End shift'), findsOneWidget);
  });

  testWidgets('View C shows the route and its next stop', (tester) async {
    gateway
      ..missions.add({
        ...fixtures.mission,
        'status': 'ACKNOWLEDGED',
        'acknowledgedAt': '2027-01-10T12:02:00Z',
        'pickupRequestedAt': '2027-01-11T09:40:00Z',
        'pickupStartedAt': '2027-01-11T09:40:02Z',
      })
      ..setAvailability('BUSY');
    gateway.pickup['collectedAt'] = '2027-01-11T10:08:00Z';
    await open(tester);
    expect(find.text('Busy'), findsOneWidget);
    expect(find.text('Route RT-038'), findsOneWidget);
    expect(find.text('1 of 2 stops completed'), findsOneWidget);
    expect(find.text('4.2 km left'), findsOneWidget);
    expect(find.text('Drop-off · Stop 2 · #LF-20270110-0042'), findsOneWidget);
    expect(find.text('Avenue Hassan II, Salé'), findsOneWidget);
    expect(find.text('1 parcel on board · 2.5 kg'), findsOneWidget);
    expect(find.text('Your vehicle'), findsNothing);
    expect(find.text('End shift'), findsNothing);
    // A new assignment still has to be acknowledged during the route.
    expect(find.text('#LF-20270110-0042'), findsOneWidget);

    await tap(tester, find.text('View stop'));
    expect(find.text('Assignment details'), findsOneWidget);
    await tap(tester, find.byType(BackButton));
    await tap(tester, find.text('View route'));
    expect(find.text('My route'), findsOneWidget);
    expect(find.text('1 of 2 stops completed'), findsOneWidget);
  });

  testWidgets('Home follows the route, and is read only without network', (
    tester,
  ) async {
    gateway
      ..missions.add({
        ...fixtures.mission,
        'status': 'ACKNOWLEDGED',
        'acknowledgedAt': '2027-01-10T12:02:00Z',
      })
      ..setAvailability('BUSY');
    await open(tester);
    expect(find.text('0 of 2 stops completed'), findsOneWidget);
    expect(find.text('No parcels on board'), findsOneWidget);
    gateway.pickup['collectedAt'] = '2027-01-11T10:08:00Z';
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.text('1 of 2 stops completed'), findsOneWidget);

    gateway.intercept = (_) => throw http.ClientException('offline');
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.text("You're offline"), findsOneWidget);
    expect(find.text('1 of 2 stops completed'), findsOneWidget);
    expect(find.text('View stop'), findsNothing);

    gateway.intercept = null;
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.text("You're offline"), findsNothing);
    expect(find.text('View stop'), findsOneWidget);
  });

  testWidgets('A busy driver cannot end the shift', (tester) async {
    gateway.setAvailability('BUSY');
    await open(tester);
    expect(find.text('Busy'), findsOneWidget);
    expect(find.text('End shift'), findsNothing);
    expect(find.text('Start shift'), findsNothing);
  });

  testWidgets('A refused end of shift reloads the real status', (tester) async {
    gateway.setAvailability('AVAILABLE');
    await open(tester);
    // The route starts after the profile was displayed.
    gateway.setAvailability('BUSY');
    await tap(tester, find.text('End shift'));
    expect(
      find.text('Complete your route before ending your shift.'),
      findsOneWidget,
    );
    expect(find.text('Busy'), findsOneWidget);
    expect(find.text('End shift'), findsNothing);
  });

  testWidgets('A suspended account cannot start a shift', (tester) async {
    gateway.driver = {...fixtures.driver, 'accountStatus': 'SUSPENDED'};
    await open(tester);
    await tap(tester, find.text('Start shift'));
    expect(find.textContaining('Your account is suspended.'), findsOneWidget);
    expect(find.text('Offline'), findsOneWidget);
  });

  testWidgets('A network failure keeps the status and allows a retry', (
    tester,
  ) async {
    await open(tester);
    gateway.intercept = (_) => throw http.ClientException('refused');
    await tap(tester, find.text('Start shift'));
    expect(find.textContaining('Unable to reach the server.'), findsOneWidget);
    expect(find.text('Offline'), findsOneWidget);

    gateway.intercept = null;
    await tap(tester, find.text('Start shift'));
    expect(find.text('Available'), findsOneWidget);
    expect(find.textContaining('Unable to reach the server.'), findsNothing);
  });

  testWidgets('An older read never hides a started shift', (tester) async {
    await open(tester);
    final stale = Completer<http.Response>();
    gateway.intercept = (request) =>
        request.method == 'GET' && request.url.path == '/api/drivers/me'
        ? stale.future
        : null;
    await tester.tap(find.byTooltip('Refresh'));
    await tester.pump();
    await tester.tap(find.text('Start shift'));
    await tester.pump();
    stale.complete(SimulatedDriverGateway.json(fixtures.driver));
    await tester.pumpAndSettle();
    expect(find.text('End shift'), findsOneWidget);
  });

  testWidgets('Shows the missions already received while offline', (
    tester,
  ) async {
    gateway.missions.add({...fixtures.mission});
    await open(tester);
    expect(find.text('#LF-20270110-0042'), findsOneWidget);
    expect(find.text('New'), findsOneWidget);
    expect(find.textContaining('Rabat → Salé\n11 Jan 2027'), findsOneWidget);
    expect(find.text("You're off duty"), findsNothing);

    gateway.removeMission(fixtures.deliveryId);
    await tap(tester, find.byTooltip('Refresh'));
    expect(find.text('Cancelled'), findsOneWidget);
    expect(find.text('New'), findsNothing);
  });

  testWidgets('Failed assignments leave the shift usable', (tester) async {
    gateway.intercept = (request) => request.url.path.endsWith('/missions')
        ? Future.value(http.Response('', 503))
        : null;
    await open(tester);
    expect(find.text('Could not load your assignments.'), findsOneWidget);
    expect(find.text("You're off duty"), findsNothing);
    expect(find.text('Start shift'), findsOneWidget);

    gateway.intercept = null;
    await tap(tester, find.text('Retry'));
    expect(find.text("You're off duty"), findsOneWidget);
  });

  testWidgets('Explains a missing profile and an expired session', (
    tester,
  ) async {
    gateway.driver = null;
    await open(tester);
    expect(find.textContaining('No driver profile is linked'), findsOneWidget);
    expect(find.text('Shift status'), findsNothing);

    gateway.intercept = (_) async => http.Response('', 401);
    await tap(tester, find.text('Retry'));
    expect(find.textContaining('Your session has expired.'), findsOneWidget);
  });

  testWidgets('A failed refresh keeps the last known status', (tester) async {
    gateway.setAvailability('AVAILABLE');
    await open(tester);
    gateway.intercept = (_) => throw http.ClientException('refused');
    await tap(tester, find.byTooltip('Refresh'));
    expect(find.textContaining('Could not refresh your profile.'), findsOne);
    expect(find.text('Available'), findsOneWidget);
  });

  testWidgets('Returning to Home or to the application reloads the data', (
    tester,
  ) async {
    await open(tester);
    expect(calls(''), 1);
    await tap(tester, find.text('Route'));
    expect(find.text('My route'), findsOneWidget);
    await tap(tester, find.text('Home'));
    expect(calls(''), 2);

    for (final state in [
      AppLifecycleState.inactive,
      AppLifecycleState.hidden,
      AppLifecycleState.paused,
      AppLifecycleState.hidden,
      AppLifecycleState.inactive,
      AppLifecycleState.resumed,
    ]) {
      tester.binding.handleAppLifecycleStateChanged(state);
    }
    await tester.pumpAndSettle();
    expect(calls(''), 3);
    // Neither leaving nor returning ends the shift.
    expect(calls('/shift/end'), 0);
  });

  testWidgets('The avatar opens the account, and Back closes it', (
    tester,
  ) async {
    await open(tester);
    await tap(tester, find.byTooltip('Account'));
    expect(find.text('Profile card'), findsOneWidget);
    expect(find.text('Shift status'), findsNothing);
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(find.text('Shift status'), findsOneWidget);

    await tap(tester, find.byTooltip('Account'));
    await tap(tester, find.text('Sign out'));
    expect(signOuts, 1);
    await tap(tester, find.text('Home'));
    expect(find.text('Shift status'), findsOneWidget);
  });

  testWidgets('Stays readable on a small screen with large text', (
    tester,
  ) async {
    tester.view
      ..physicalSize = const Size(320, 568)
      ..devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 1.5;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    gateway
      ..missions.add({...fixtures.mission})
      ..setAvailability('AVAILABLE');
    await open(tester);
    expect(tester.takeException(), isNull);
    await tap(tester, find.text('End shift'));
    expect(find.text('Offline'), findsOneWidget);
  });
}
