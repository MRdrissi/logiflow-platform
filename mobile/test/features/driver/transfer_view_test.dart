import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/driver/presentation/driver_labels.dart';
import 'package:mobile/features/driver/presentation/screens/driver_home_screen.dart';

import 'driver_fixtures.dart' as fixtures;
import 'simulated_driver_gateway.dart';

/// DRV-07 and DRV-03 (view C), with the state rules of the simulated Gateway.
void main() {
  const transfers = '/api/drivers/me/transfers';
  late SimulatedDriverGateway gateway;

  setUp(() {
    gateway = SimulatedDriverGateway()..now = DateTime.now().toUtc();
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
          onSignOut: () {},
          readPosition: () async => (latitude: 33.957, longitude: -6.87),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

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

  int sent(String path) => gateway.requests
      .where((r) => r.method == 'POST' && r.url.path == path)
      .length;

  /// Youssef reports a breakdown with the parcel on board.
  Future<void> breakDown(WidgetTester tester) async {
    gateway.collect(fixtures.deliveryId);
    await open(tester);
    await tap(tester, 'Report an incident');
    final field = find.ancestor(
      of: find.text('Incident type'),
      matching: find.byType(InputDecorator),
    );
    await tester.ensureVisible(field.first);
    await tester.tap(field.first);
    await tester.pumpAndSettle();
    await tap(tester, 'Vehicle breakdown');
    await tap(tester, 'Submit report');
  }

  testWidgets('The sender hands over once a receiver is known', (tester) async {
    await breakDown(tester);
    gateway.decide('TRANSFER_OPENED');
    await wait(tester, 2);
    expect(find.text('View handoff'), findsNothing);

    gateway
      ..decide('TRANSFER_ASSIGNED', driver: 'Sara Amrani')
      ..transfer = {...fixtures.transfer};
    await wait(tester, 30);
    await tap(tester, 'View handoff');
    expect(find.text('Hand over parcel'), findsOneWidget);
    expect(find.text('INC-014 · #LF-20270110-0042'), findsOneWidget);
    expect(find.text('Handoff: Meeting point INC-014, Rabat'), findsOneWidget);
    expect(find.text('Documents · 0.5 kg'), findsOneWidget);
    expect(find.text('Omar Idrissi · RT-032'), findsOneWidget);
    expect(find.text('Sara Amrani · RT-041'), findsOneWidget);
    expect(find.text('Awaiting transfer'), findsOneWidget);
    expect(find.text('Confirm only after handing it to Sara.'), findsOneWidget);

    await tap(tester, 'Confirm handover');
    expect(find.text('Handover confirmed'), findsOneWidget);
    expect(find.textContaining('until Sara confirms'), findsOneWidget);
    expect(find.text('Confirm handover'), findsNothing);
    expect(sent('$transfers/${fixtures.deliveryId}/confirm-handover'), 1);

    // Sara confirms the receipt.
    gateway.transfer = null;
    gateway.removeMission(fixtures.deliveryId, status: 'REASSIGNED');
    await wait(tester, 5);
    expect(find.text('Handoff complete'), findsOneWidget);
    expect(find.textContaining('Sara Amrani has the parcel'), findsOneWidget);

    await tester.tap(find.byType(BackButton));
    await tester.pumpAndSettle();
    expect(find.text('Incident details'), findsOneWidget);
    expect(find.text('View handoff'), findsNothing);
  });

  testWidgets('A receiver who changes cancels the displayed handover', (
    tester,
  ) async {
    await breakDown(tester);
    gateway
      ..decide('TRANSFER_ASSIGNED', driver: 'Sara Amrani')
      ..transfer = {...fixtures.transfer};
    await wait(tester, 30);
    await tap(tester, 'View handoff');

    gateway.transfer = {
      ...fixtures.transfer,
      'status': 'AWAITING_DRIVER',
      'to': null,
      'meetingPoint': null,
    };
    await tap(tester, 'Confirm handover');
    expect(
      find.text('No driver can receive this parcel yet. Keep it with you.'),
      findsOneWidget,
    );
    expect(find.text('Searching for another driver'), findsOneWidget);
    expect(find.text('Confirm handover'), findsNothing);
  });

  testWidgets('An updated route blocks every stop until it is acknowledged', (
    tester,
  ) async {
    gateway
      ..setAvailability('AVAILABLE')
      ..receiveFromOmar();
    await open(tester);
    expect(
      find.text('Route updated ${momentLabel(gateway.now)}'),
      findsOneWidget,
    );
    await tap(tester, 'View updated route');
    expect(find.text('Updated route'), findsOneWidget);
    expect(find.text('New handoff after a breakdown.'), findsOneWidget);
    expect(find.text('Omar Idrissi · INC-014'), findsOneWidget);
    expect(find.text('Meet Omar to receive the parcel'), findsOneWidget);
    expect(find.text('Drop-off after handoff'), findsOneWidget);
    expect(find.text('On hold'), findsOneWidget);
    expect(find.text('View stop'), findsNothing);

    await tap(tester, 'Acknowledge update');
    expect(find.text('My route'), findsOneWidget);
    expect(find.text('View stop'), findsOneWidget);
    expect(
      sent('/api/drivers/me/missions/${fixtures.transferredId}/acknowledge'),
      1,
    );
    // The other assignment keeps its own acknowledgement.
    expect(gateway.missions.last['status'], 'ASSIGNED');

    await tap(tester, 'Home');
    expect(find.text('View updated route'), findsNothing);
  });

  testWidgets('Home gives no stop of an updated route', (tester) async {
    gateway
      ..collect(fixtures.deliveryId)
      ..receiveFromOmar();
    await open(tester);
    expect(find.text('Next stop'), findsOneWidget);
    expect(find.text('View stop'), findsNothing);
    await tap(tester, '#LF-20270110-0077');
    await tap(tester, 'View updated route');
    expect(find.text('Acknowledge update'), findsOneWidget);
  });

  testWidgets('A lost acknowledgement can be sent again', (tester) async {
    gateway
      ..setAvailability('AVAILABLE')
      ..receiveFromOmar();
    await open(tester);
    await tap(tester, 'Route');
    gateway.intercept = (request) => request.url.path.endsWith('/acknowledge')
        ? throw http.ClientException('offline')
        : null;
    await tap(tester, 'Acknowledge update');
    expect(find.textContaining('Unable to reach the server'), findsOneWidget);
    expect(find.text('View stop'), findsNothing);

    gateway.intercept = null;
    await tap(tester, 'Acknowledge update');
    expect(find.text('My route'), findsOneWidget);
  });

  testWidgets(
    'The receiver waits for the handover, then resumes the delivery',
    (tester) async {
      gateway
        ..setAvailability('AVAILABLE')
        ..receiveFromOmar();
      await open(tester);
      await tap(tester, 'Route');
      await tap(tester, 'Acknowledge update');
      await tap(tester, 'View stop');
      expect(find.text('Receive parcel'), findsOneWidget);
      expect(find.text('Incoming parcel'), findsOneWidget);
      expect(find.text('Omar confirms the handover first.'), findsOneWidget);
      expect(enabled(tester, 'Confirm receipt'), isFalse);

      gateway.handOver();
      await wait(tester, 5);
      expect(
        find.text('Omar confirmed ${momentLabel(gateway.now)}'),
        findsOneWidget,
      );
      expect(
        find.text('Confirm only with the parcel in hand.'),
        findsOneWidget,
      );
      await tap(tester, 'Confirm receipt');
      expect(find.text('Receipt confirmed'), findsOneWidget);
      expect(find.text('Delivery resumed'), findsNothing);

      final arrival = gateway.now.add(const Duration(minutes: 27));
      gateway.resume(arrival: arrival, delay: 8);
      await wait(tester, 2);
      expect(find.text('Delivery resumed'), findsOneWidget);
      expect(find.text('Handoff complete'), findsOneWidget);
      expect(find.text('RT-041 · Sara Amrani'), findsOneWidget);
      expect(find.text('Client tracking updated'), findsOneWidget);
      expect(find.text('Handover confirmed'), findsOneWidget);
      expect(find.text('8 min late'), findsOneWidget);
      expect(find.text('New ETA'), findsOneWidget);
      expect(find.text(clockLabel(arrival)), findsOneWidget);

      await tap(tester, 'View next stop');
      expect(find.text('Receive parcel'), findsNothing);
    },
  );

  testWidgets('A lost answer still finds the confirmed receipt', (
    tester,
  ) async {
    gateway
      ..setAvailability('AVAILABLE')
      ..receiveFromOmar()
      ..handOver();
    await open(tester);
    await tap(tester, 'Route');
    await tap(tester, 'Acknowledge update');
    await tap(tester, 'View stop');
    var lost = false;
    gateway.intercept = (request) {
      if (lost || !request.url.path.endsWith('/confirm-receipt')) return null;
      lost = true;
      gateway.answer(request);
      throw http.ClientException('offline');
    };
    await tap(tester, 'Confirm receipt');
    await wait(tester, 5);
    expect(find.text('Receipt confirmed'), findsOneWidget);
    expect(find.text('Confirm receipt'), findsNothing);
  });

  testWidgets('A receiver replaced before the handoff has no action', (
    tester,
  ) async {
    gateway
      ..setAvailability('AVAILABLE')
      ..receiveFromOmar();
    await open(tester);
    await tap(tester, 'Route');
    await tap(tester, 'Acknowledge update');
    await tap(tester, 'View stop');
    gateway
      ..transfer = null
      ..removeMission(fixtures.transferredId, status: 'REASSIGNED');
    await wait(tester, 5);
    expect(find.text('Transfer removed'), findsOneWidget);
    expect(find.text('Confirm receipt'), findsNothing);
  });

  testWidgets('The transfer fits a narrow screen with a large text', (
    tester,
  ) async {
    tester.view
      ..physicalSize = const Size(320, 568)
      ..devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    gateway
      ..setAvailability('AVAILABLE')
      ..receiveFromOmar()
      ..handOver();
    await open(tester);
    await tap(tester, 'Route');
    await tap(tester, 'Acknowledge update');
    await tap(tester, 'View stop');
    await tap(tester, 'Confirm receipt');
    gateway.resume(arrival: gateway.now, delay: 8);
    await wait(tester, 2);
    await tester.ensureVisible(find.text('View next stop'));
    expect(tester.takeException(), isNull);
  });

  test('Refuses an inconsistent transfer', () async {
    for (final change in <Json>[
      {'to': null},
      {'status': 'AWAITING_RECEIPT'},
      {'status': 'COMPLETED'},
      {'status': 'LOST'},
    ]) {
      gateway.transfer = {...fixtures.transfer, ...change};
      await expectLater(gateway.repository().transfers(), throwsException);
    }
  });
}
