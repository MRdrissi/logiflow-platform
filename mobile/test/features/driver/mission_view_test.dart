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
  const id = fixtures.deliveryId;
  late SimulatedDriverGateway gateway;

  setUp(() {
    gateway = SimulatedDriverGateway()..now = DateTime.now().toUtc();
    gateway.missions.single['parcel'] = {
      'category': 'ELECTRONICS',
      'weightKg': 2.5,
      'fragile': true,
    };
  });

  Future<void> tap(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  Future<void> openMission(WidgetTester tester) async {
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
    await tap(tester, find.text('#LF-20270110-0042'));
  }

  int acknowledgements() => gateway.requests
      .where((r) => r.url.path == '/api/drivers/me/missions/$id/acknowledge')
      .length;

  testWidgets('View A shows the new assignment', (tester) async {
    final assigned = DateTime.now().subtract(const Duration(days: 2)).toUtc();
    gateway.missions.single['assignedAt'] = assigned.toIso8601String();
    await openMission(tester);
    expect(find.text('New assignment'), findsOneWidget);
    expect(
      find.text(
        'Assigned on ${dayLabel(assigned.toLocal())} '
        'at ${clockLabel(assigned)}',
      ),
      findsOneWidget,
    );
    expect(find.text('Your route includes this delivery.'), findsOneWidget);
    expect(find.text('Scheduled'), findsOneWidget);
    expect(find.text('11 Jan 2027 · RT-038'), findsOneWidget);
    expect(find.text('Avenue Mohammed V, Rabat'), findsOneWidget);
    expect(find.text('Avenue Hassan II, Salé'), findsOneWidget);
    for (final (start, end) in [
      (DateTime.utc(2027, 1, 11, 9, 45), DateTime.utc(2027, 1, 11, 10, 15)),
      (DateTime.utc(2027, 1, 11, 10, 45), DateTime.utc(2027, 1, 11, 11, 15)),
    ]) {
      expect(
        find.text('${clockLabel(start)} – ${clockLabel(end)}'),
        findsOneWidget,
      );
    }
    expect(find.text('Electronics · 2.5 kg · Fragile'), findsOneWidget);
    expect(find.text('Acknowledge'), findsOneWidget);
    expect(find.text('View route'), findsNothing);
    expect(find.byType(NavigationBar), findsOneWidget);
  });

  testWidgets('Acknowledges once and shows view B with the recorded time', (
    tester,
  ) async {
    await openMission(tester);
    final pending = Completer<void>();
    gateway.intercept = (request) =>
        request.method == 'POST' && !pending.isCompleted
        ? pending.future.then((_) => gateway.answer(request))
        : null;
    await tester.ensureVisible(find.text('Acknowledge'));
    await tester.tap(find.text('Acknowledge'));
    await tester.pump();
    await tester.tap(find.text('Acknowledging...'));
    await tester.pump();
    pending.complete();
    await tester.pumpAndSettle();
    expect(acknowledgements(), 1);
    expect(find.text('Assignment details'), findsOneWidget);
    expect(
      find.text('Acknowledged at ${clockLabel(gateway.now)}'),
      findsOneWidget,
    );
    expect(find.text('Pickup has not started.'), findsOneWidget);
    expect(find.text('Scheduled'), findsOneWidget);
    expect(find.text('Acknowledge'), findsNothing);

    // Without network, the view reopens on the acknowledged mission.
    final online = gateway.intercept;
    gateway.intercept = (_) => throw http.ClientException('refused');
    await tap(tester, find.byTooltip('Account'));
    await tap(tester, find.byType(BackButton));
    expect(find.text('Assignment details'), findsOneWidget);
    gateway.intercept = online;

    await tap(tester, find.byType(BackButton));
    expect(find.text('Acknowledged'), findsOneWidget);
    expect(find.text('New'), findsNothing);
  });

  testWidgets('View route opens the Route tab', (tester) async {
    await openMission(tester);
    await tap(tester, find.text('Acknowledge'));
    await tap(tester, find.text('View route'));
    expect(find.text('My route'), findsOneWidget);
    expect(find.text('Assignment details'), findsNothing);
  });

  testWidgets('The incident link opens the report of this delivery', (
    tester,
  ) async {
    await openMission(tester);
    await tap(tester, find.text('Report an incident'));
    expect(find.text('#LF-20270110-0042 · Pickup'), findsOneWidget);
    await tap(tester, find.byType(BackButton));
    expect(find.text('New assignment'), findsOneWidget);
  });

  testWidgets('A lost response can be acknowledged again', (tester) async {
    await openMission(tester);
    final first = gateway.now;
    // The server records the time, but the response never arrives.
    gateway.intercept = (request) {
      gateway.answer(request);
      throw http.ClientException('lost');
    };
    await tap(tester, find.text('Acknowledge'));
    expect(find.textContaining('Unable to reach the server.'), findsOneWidget);
    expect(find.text('Acknowledge'), findsOneWidget);

    gateway
      ..intercept = null
      ..now = first.add(const Duration(minutes: 5));
    await tap(tester, find.text('Acknowledge'));
    expect(find.text('Acknowledged at ${clockLabel(first)}'), findsOneWidget);
    expect(find.textContaining('Unable to reach the server.'), findsNothing);
  });

  void expectNoAction() {
    expect(find.text('Acknowledge'), findsNothing);
    expect(find.text('View route'), findsNothing);
    expect(find.textContaining('Report an incident'), findsNothing);
  }

  testWidgets('View C explains a cancellation found on acknowledging', (
    tester,
  ) async {
    await openMission(tester);
    gateway.removeMission(id);
    await tap(tester, find.text('Acknowledge'));
    expect(find.text('Assignment removed'), findsOneWidget);
    expect(find.text('Cancelled by the client'), findsOneWidget);
    expect(find.text('The pickup had not started.'), findsOneWidget);
    expect(find.text('Cancelled'), findsOneWidget);
    expect(find.text('Avenue Mohammed V, Rabat'), findsOneWidget);
    expect(find.text('Avenue Hassan II, Salé'), findsOneWidget);
    expect(find.text('at ${clockLabel(gateway.now)}'), findsOneWidget);
    expect(
      find.textContaining('Both stops were removed from RT-038.'),
      findsOneWidget,
    );
    expectNoAction();

    await tap(tester, find.text('View updated route'));
    expect(find.text('My route'), findsOneWidget);
  });

  testWidgets('A reassignment opened from Home never offers an action', (
    tester,
  ) async {
    gateway.removeMission(id, status: 'REASSIGNED');
    await openMission(tester);
    expect(find.text('Reassigned to another driver'), findsOneWidget);
    expect(find.text('You no longer have this delivery.'), findsOneWidget);
    expect(find.text('Reassigned'), findsOneWidget);
    expect(find.text('View updated route'), findsOneWidget);
    expectNoAction();
  });

  testWidgets('A parcel to receive from another driver leads to the route', (
    tester,
  ) async {
    gateway.missions.single['status'] = 'INCOMING';
    await openMission(tester);
    expect(find.text('Transfer from another driver'), findsOneWidget);
    expect(find.text('Acknowledge'), findsNothing);
    expect(find.text('View updated route'), findsOneWidget);
  });

  testWidgets('A completed mission shows the handover and no action', (
    tester,
  ) async {
    await openMission(tester);
    await tap(tester, find.text('Acknowledge'));
    gateway.completeMission(id);
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.textContaining('Delivered '), findsOneWidget);
    expect(
      find.text('The parcel was handed over to the recipient.'),
      findsOneWidget,
    );
    expect(find.text('Delivered'), findsOneWidget);
    expect(find.text('Scheduled'), findsNothing);
    expect(find.textContaining('Report an incident'), findsNothing);

    // Nothing is left to check.
    final reads = gateway.requests.length;
    await tester.pump(const Duration(seconds: 90));
    expect(gateway.requests, hasLength(reads));
  });

  testWidgets('A failed mission is closed and has no action', (tester) async {
    await openMission(tester);
    await tap(tester, find.text('Acknowledge'));
    gateway.failMission(id);
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.textContaining('Closed '), findsOneWidget);
    expect(find.text('Failed'), findsOneWidget);
    expect(find.textContaining('Report an incident'), findsNothing);
  });

  testWidgets('A mission removed while it is open updates the view', (
    tester,
  ) async {
    await openMission(tester);
    await tap(tester, find.text('Acknowledge'));
    gateway.removeMission(id);
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.text('Cancelled by the client'), findsOneWidget);
    expectNoAction();

    // Nothing is left to check.
    final reads = gateway.requests.length;
    await tester.pump(const Duration(seconds: 90));
    expect(gateway.requests, hasLength(reads));
  });

  testWidgets('A failed check stays silent and stops with the view', (
    tester,
  ) async {
    await openMission(tester);
    gateway.intercept = (_) => throw http.ClientException('refused');
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.text('Acknowledge'), findsOneWidget);
    expect(find.textContaining('Unable to reach the server.'), findsNothing);

    gateway.intercept = null;
    await tap(tester, find.byType(BackButton));
    int reads() => gateway.requests
        .where((request) => request.url.path.contains('/missions/'))
        .length;
    final before = reads();
    await tester.pump(const Duration(seconds: 90));
    expect(reads(), before);
  });

  testWidgets('Returning to the application checks the mission', (
    tester,
  ) async {
    await openMission(tester);
    for (final state in [
      AppLifecycleState.inactive,
      AppLifecycleState.hidden,
      AppLifecycleState.paused,
    ]) {
      tester.binding.handleAppLifecycleStateChanged(state);
    }
    gateway.removeMission(id);
    final reads = gateway.requests.length;
    await tester.pump(const Duration(seconds: 60));
    expect(gateway.requests, hasLength(reads));
    for (final state in [
      AppLifecycleState.hidden,
      AppLifecycleState.inactive,
      AppLifecycleState.resumed,
    ]) {
      tester.binding.handleAppLifecycleStateChanged(state);
    }
    await tester.pumpAndSettle();
    expect(find.text('Assignment removed'), findsOneWidget);
  });

  testWidgets('A known removal without its details offers no action', (
    tester,
  ) async {
    await openMission(tester);
    gateway.removeMission(id);
    gateway.intercept = (request) =>
        request.method == 'GET' ? throw http.ClientException('refused') : null;
    await tap(tester, find.text('Acknowledge'));
    expect(find.text('This assignment was removed.'), findsOneWidget);
    expectNoAction();

    gateway.intercept = null;
    await tap(tester, find.text('Retry'));
    expect(find.text('Cancelled by the client'), findsOneWidget);
  });

  testWidgets('An older read never hides the acknowledgement', (tester) async {
    await openMission(tester);
    final before = {...gateway.missions.single};
    final stale = Completer<http.Response>();
    gateway.intercept = (request) =>
        request.method == 'GET' ? stale.future : null;
    // Reopening the mission starts a read that stays pending.
    await tap(tester, find.byTooltip('Account'));
    await tester.tap(find.byType(BackButton));
    await tester.pump();
    await tester.tap(find.text('Acknowledge'));
    await tester.pump();
    stale.complete(SimulatedDriverGateway.json(before));
    await tester.pumpAndSettle();
    expect(find.text('Assignment details'), findsOneWidget);
  });

  testWidgets('A mission that is not available shows no data', (tester) async {
    await openMission(tester);
    gateway.missions.clear();
    await tap(tester, find.text('Acknowledge'));
    expect(find.text('This assignment is not available.'), findsOneWidget);
    expect(find.text('Acknowledge'), findsNothing);
    expect(find.text('#LF-20270110-0042'), findsNothing);
  });

  testWidgets('Back closes the account, then the mission', (tester) async {
    await openMission(tester);
    await tap(tester, find.byTooltip('Account'));
    expect(find.text('Profile card'), findsOneWidget);
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(find.text('New assignment'), findsOneWidget);
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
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
    await openMission(tester);
    await tap(tester, find.text('Acknowledge'));
    expect(find.text('View route'), findsOneWidget);
  });
}
