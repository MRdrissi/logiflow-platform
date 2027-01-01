import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/driver/domain/incident.dart';
import 'package:mobile/features/driver/presentation/driver_labels.dart';
import 'package:mobile/features/driver/presentation/screens/driver_home_screen.dart';

import 'driver_fixtures.dart' as fixtures;
import 'simulated_driver_gateway.dart';

/// DRV-06, with the state rules of the simulated Gateway.
void main() {
  const incidentsPath = '/api/drivers/me/incidents';
  const returnPath = '/api/deliveries/${fixtures.deliveryId}/return';
  late SimulatedDriverGateway gateway;
  DevicePosition? position;

  setUp(() {
    position = (latitude: 33.957, longitude: -6.87);
    gateway = SimulatedDriverGateway()
      ..now = DateTime.now().toUtc()
      ..collect(fixtures.deliveryId);
  });

  Future<void> tap(WidgetTester tester, String label) async {
    final finder = find.text(label).last;
    await tester.ensureVisible(finder);
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  Future<void> wait(WidgetTester tester, int seconds) async {
    await tester.pump(Duration(seconds: seconds));
    await tester.pumpAndSettle();
  }

  Future<void> open(WidgetTester tester) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        home: DriverHomeScreen(
          repository: gateway.repository(),
          profileCard: const Text('Profile card'),
          refreshCount: 0,
          onRefresh: () {},
          onSignOut: () {},
          readPosition: () async => position,
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  Future<void> choose(WidgetTester tester, String field, String value) async {
    final finder = find.ancestor(
      of: find.text(field),
      matching: find.byType(InputDecorator),
    );
    await tester.ensureVisible(finder.first);
    await tester.tap(finder.first);
    await tester.pumpAndSettle();
    await tester.tap(find.text(value).last);
    await tester.pumpAndSettle();
  }

  bool enabled(WidgetTester tester, String label) =>
      tester
          .widget<ButtonStyleButton>(
            find.ancestor(
              of: find.text(label),
              matching: find.bySubtype<ButtonStyleButton>(),
            ),
          )
          .onPressed !=
      null;

  List<http.Request> reports() => [
    for (final request in gateway.requests)
      if (request.method == 'POST' && request.url.path == incidentsPath)
        request,
  ];

  /// The driver arrived at the drop-off [minutes] ago.
  void arrive(int minutes) {
    final arrivedAt = gateway.now.subtract(Duration(minutes: minutes));
    gateway
      ..acceptDropOff(fixtures.deliveryId)
      ..dropOff['arrivedAt'] = arrivedAt.toIso8601String()
      ..missions.first['dropOffRequestedAt'] = arrivedAt.toIso8601String()
      ..missions.first['dropOffReachedAt'] = arrivedAt.toIso8601String();
  }

  testWidgets('A breakdown interrupts the route and keeps the parcel', (
    tester,
  ) async {
    await open(tester);
    await tap(tester, 'Report an incident');
    expect(find.text('RT-038 · Youssef Test'), findsOneWidget);
    expect(find.text('Entire route'), findsOneWidget);
    expect(enabled(tester, 'Submit report'), isFalse);

    await choose(tester, 'Incident type', 'Vehicle breakdown');
    expect(find.textContaining('your shift ends'), findsOneWidget);
    await tester.enterText(
      find.byType(TextField),
      '  The van will not start.  ',
    );
    await tap(tester, 'Add my position');
    expect(find.text('Your current position is attached.'), findsOneWidget);
    await tap(tester, 'Submit report');

    expect(jsonDecode(reports().single.body), {
      'scope': 'ROUTE',
      'reason': 'VEHICLE_BREAKDOWN',
      'description': 'The van will not start.',
      'deliveryId': null,
      'position': {'latitude': 33.957, 'longitude': -6.87},
    });
    expect(find.text('Incident details'), findsOneWidget);
    expect(find.text('INC-14 · RT-038'), findsOneWidget);
    expect(find.text('Route interrupted'), findsOneWidget);
    expect(find.text('Keep the parcel until handoff.'), findsOneWidget);
    expect(find.text('In your care'), findsOneWidget);
    expect(find.textContaining('another driver is being'), findsOneWidget);

    // The timeline follows the decisions of the system.
    gateway
      ..decide('TRANSFER_OPENED')
      ..decide('TRANSFER_ASSIGNED', driver: 'Sara Amrani');
    await wait(tester, 2);
    expect(find.text('Assigned to Sara Amrani'), findsOneWidget);
    expect(
      find.text('Wait for Sara Amrani to take the parcel.'),
      findsOneWidget,
    );
    expect(enabled(tester, 'View handoff (coming soon)'), isFalse);

    // The incident stays reachable, and the parcel leaves after the receipt.
    await tap(tester, 'Home');
    expect(find.text('INC-14 · Vehicle breakdown'), findsOneWidget);
    await tap(tester, 'INC-14 · Vehicle breakdown');
    expect(find.text('In your care'), findsOneWidget);
    gateway
      ..decide('RECEIPT_CONFIRMED', driver: 'Sara Amrani')
      ..removeMission(fixtures.deliveryId, status: 'REASSIGNED');
    await wait(tester, 30);
    expect(find.text('In your care'), findsNothing);
    expect(find.text('Receipt confirmed by Sara Amrani'), findsOneWidget);
  });

  testWidgets('An invalid report cannot be sent', (tester) async {
    await open(tester);
    await tap(tester, 'View stop');
    await tap(tester, 'Report an incident');
    expect(find.text('#LF-20270110-0042 · Drop-off'), findsOneWidget);

    // Only what can happen at a drop-off.
    await tester.tap(find.text('Incident type'));
    await tester.pumpAndSettle();
    expect(find.text('Sender unavailable'), findsNothing);
    expect(find.text('Vehicle breakdown'), findsNothing);
    await tester.tap(find.text('Other').last);
    await tester.pumpAndSettle();

    expect(find.text('Required'), findsOneWidget);
    expect(enabled(tester, 'Submit report'), isFalse);
    await tester.enterText(find.byType(TextField), '   ');
    await tester.pumpAndSettle();
    expect(enabled(tester, 'Submit report'), isFalse);
    await tester.enterText(find.byType(TextField), 'The street is closed.');
    await tester.pumpAndSettle();
    expect(enabled(tester, 'Submit report'), isTrue);

    // Not arrived yet.
    await choose(tester, 'Incident type', 'Parcel refused');
    expect(find.textContaining('once your arrival is recorded'), findsOne);
    expect(enabled(tester, 'Submit report'), isFalse);

    // Another scope has other reasons: the choice is lost.
    await choose(tester, 'Affected operations', 'Entire route');
    expect(find.text('Parcel refused'), findsNothing);
    expect(enabled(tester, 'Submit report'), isFalse);

    // Back to the stop on screen before the report.
    await tap(tester, 'Cancel');
    expect(find.text('Drop-off details'), findsOneWidget);
    expect(reports(), isEmpty);
  });

  testWidgets('An absence waits ten minutes after the arrival', (tester) async {
    arrive(4);
    await open(tester);
    await tap(tester, 'View stop');
    await tap(tester, 'Report an incident');
    await choose(tester, 'Incident type', 'Recipient unavailable');
    expect(find.textContaining('before reporting an absence'), findsOneWidget);
    expect(enabled(tester, 'Submit report'), isFalse);

    // The system can correct the arrival: it is read again.
    arrive(11);
    await wait(tester, 5);
    expect(find.textContaining('before reporting an absence'), findsNothing);
    await tap(tester, 'Submit report');
    expect(find.text('Report received'), findsOneWidget);

    final next = gateway.now.add(const Duration(minutes: 30));
    gateway.missions.first['nextAttemptAt'] = next.toIso8601String();
    gateway.decide('ATTEMPT_RESCHEDULED', attempt: 1, nextAttemptAt: next);
    await wait(tester, 2);
    expect(
      find.textContaining('Come back from ${clockLabel(next)}.'),
      findsOneWidget,
    );
    expect(find.text('Next attempt from ${clockLabel(next)}'), findsOneWidget);
    expect(find.text('In your care'), findsOneWidget);
    expect(find.text('View return'), findsNothing);
  });

  testWidgets('A lost answer sends the same report again', (tester) async {
    await open(tester);
    await tap(tester, 'Report an incident');
    await choose(tester, 'Incident type', 'Other');
    await tester.enterText(find.byType(TextField), 'The road is closed.');
    await tester.pumpAndSettle();

    gateway.intercept = (request) {
      if (request.method != 'POST') return null;
      gateway.answer(request);
      throw http.ClientException('Lost answer');
    };
    await tap(tester, 'Submit report');
    expect(find.textContaining('No answer was received.'), findsOneWidget);
    // Another text would be another incident.
    expect(tester.widget<TextField>(find.byType(TextField)).enabled, isFalse);

    gateway.intercept = null;
    await tap(tester, 'Submit report');
    expect(find.text('Report recorded'), findsOneWidget);
    expect(gateway.incidents, hasLength(1));
    expect(
      reports().map((request) => request.headers['Idempotency-Key']).toSet(),
      hasLength(1),
    );
  });

  testWidgets('A refusal explains why and can be corrected', (tester) async {
    position = null;
    arrive(1);
    await open(tester);
    await tap(tester, 'View stop');
    await tap(tester, 'Report an incident');
    await choose(tester, 'Incident type', 'Parcel refused');
    await tap(tester, 'Add my position');
    expect(find.textContaining('You can still report.'), findsOneWidget);

    gateway.intercept = (request) => request.method == 'POST'
        ? Future.value(SimulatedDriverGateway.error(409, 'DRIVER_NOT_ARRIVED'))
        : null;
    await tap(tester, 'Submit report');
    expect(
      find.text('Report this once your arrival is recorded.'),
      findsOneWidget,
    );
    gateway.intercept = null;
    await tap(tester, 'Submit report');
    expect(jsonDecode(reports().last.body)['position'], isNull);
    expect(
      reports().map((request) => request.headers['Idempotency-Key']).toSet(),
      hasLength(2),
    );
  });

  testWidgets('Two absences lead to the return, closed by the sender', (
    tester,
  ) async {
    arrive(11);
    await open(tester);
    await tap(tester, 'View stop');
    await tap(tester, 'Report an incident');
    await choose(tester, 'Incident type', 'Recipient unavailable');
    await tap(tester, 'Submit report');
    gateway
      ..decide('ATTEMPTS_EXHAUSTED', attempt: 2)
      ..decide('RETURN_PLANNED')
      ..requireReturn(fixtures.deliveryId);
    await wait(tester, 2);
    expect(find.text('Return required'), findsOneWidget);
    await tap(tester, 'View return');

    // View C.
    expect(find.text('INC-14 · #LF-20270110-0042'), findsOneWidget);
    expect(find.text('Recipient unavailable'), findsOneWidget);
    expect(find.text('Second attempt unsuccessful.'), findsOneWidget);
    expect(find.text('2 of 2'), findsOneWidget);
    expect(find.text('At least 10 minutes'), findsOneWidget);
    expect(find.text('Avenue Mohammed V, Rabat'), findsOneWidget);
    expect(find.text('Still on board'), findsOneWidget);
    // Nothing else than the return: no way to force the failure.
    expect(
      tester
          .widgetList<FilledButton>(find.byType(FilledButton))
          .map((button) => (button.child! as Text).data),
      ['View return stop'],
    );
    await tap(tester, 'View return stop');

    expect(find.text('Return details'), findsOneWidget);
    expect(find.text('Amal Test'), findsOneWidget);
    expect(find.text('Time window'), findsNothing);
    await tap(tester, 'Start return');
    await wait(tester, 2);
    await tap(tester, 'Arrived at sender');
    await tester.enterText(find.byType(TextField), '000000');
    await tester.pumpAndSettle();
    await tap(tester, 'Confirm return');
    expect(find.text('This code is not correct.'), findsOneWidget);
    expect(gateway.missions.first['completedAt'], isNull);
    await tester.enterText(find.byType(TextField), '482913');
    await tester.pumpAndSettle();
    await tap(tester, 'Confirm return');

    expect(find.text('Return complete'), findsOneWidget);
    expect(find.text('Failed'), findsOneWidget);
    expect(find.text('No parcels on board'), findsOneWidget);
    expect(find.text('Call sender'), findsNothing);
    expect(find.text('Report an incident'), findsNothing);
    expect(
      gateway.requests
          .where((request) => request.method == 'POST')
          .map((request) => request.url.path)
          .skip(1),
      [
        '/api/drivers/me/missions/${fixtures.deliveryId}/start-return',
        '$returnPath/arrival',
        '$returnPath/confirmation',
        '$returnPath/confirmation',
      ],
    );
  });

  testWidgets('An absent sender delays the return, without closing it', (
    tester,
  ) async {
    gateway.requireReturn(fixtures.deliveryId);
    gateway.missions.first['nextAttemptAt'] = gateway.now
        .add(const Duration(minutes: 30))
        .toIso8601String();
    await open(tester);
    // The assignment leads to the return too, here without its incident.
    await tap(tester, '#LF-20270110-0042');
    await tap(tester, 'View return');
    expect(find.text('Parcel not delivered'), findsOneWidget);
    expect(find.text('Attempts'), findsNothing);
    await tap(tester, 'View return stop');
    expect(find.textContaining('Next attempt from'), findsOneWidget);
    expect(enabled(tester, 'Start return'), isFalse);
    expect(find.text('Report an incident'), findsOneWidget);
  });

  testWidgets('A return has no time window on the route', (tester) async {
    gateway.requireReturn(fixtures.deliveryId);
    await open(tester);
    await tap(tester, 'Route');
    expect(find.text('Return to sender · #LF-20270110-0042'), findsOneWidget);
    expect(find.textContaining(' – '), findsNothing);
  });

  testWidgets('A transfer can have a longer time window', (tester) async {
    final startAt = gateway.now;
    gateway.missions.first['destination'] = {
      ...gateway.missions.first['destination'] as Map<String, Object?>,
      'timeWindow': {
        'startAt': startAt.toIso8601String(),
        'endAt': startAt.add(const Duration(minutes: 95)).toIso8601String(),
      },
    };
    await open(tester);
    await tap(tester, 'Route');
    expect(
      find.textContaining(
        ' – ${clockLabel(startAt.add(const Duration(minutes: 95)))}',
      ),
      findsOneWidget,
    );
  });

  testWidgets('Fits a narrow screen with a large text', (tester) async {
    tester.view.physicalSize = const Size(320, 640);
    tester.view.devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearAllTestValues);
    arrive(11);
    await open(tester);
    await tap(tester, 'View stop');
    await tap(tester, 'Report an incident');
    await choose(tester, 'Incident type', 'Recipient unavailable');
    await tap(tester, 'Submit report');
    gateway
      ..decide('ATTEMPTS_EXHAUSTED', attempt: 2)
      ..decide('RETURN_PLANNED')
      ..requireReturn(fixtures.deliveryId);
    await wait(tester, 2);
    await tap(tester, 'View return');
    await tap(tester, 'View return stop');
    expect(tester.takeException(), isNull);
  });
}
