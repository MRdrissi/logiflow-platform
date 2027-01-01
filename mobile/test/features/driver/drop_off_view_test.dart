import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/driver/presentation/driver_labels.dart';
import 'package:mobile/features/driver/presentation/screens/driver_home_screen.dart';

import 'driver_fixtures.dart' as fixtures;
import 'simulated_driver_gateway.dart';

/// DRV-05, with the state rules of the simulated Gateway. The code entry and the
/// refusals shared with DRV-04 are covered by pickup_view_test.dart.
void main() {
  const missionPath = '/api/drivers/me/missions/${fixtures.deliveryId}';
  const dropOffPath = '/api/deliveries/${fixtures.deliveryId}/drop-off';
  late SimulatedDriverGateway gateway;

  setUp(() {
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

  Future<void> openDropOff(WidgetTester tester) async {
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
    await tap(tester, 'View stop');
  }

  Future<void> verifyRecipient(WidgetTester tester) async {
    gateway.missions.first['dropOffRequestedAt'] = '2027-01-11T10:10:00Z';
    gateway.acceptDropOff(fixtures.deliveryId);
    await openDropOff(tester);
    await tap(tester, 'Arrived at drop-off');
    await tester.enterText(find.byType(TextField), '482913');
    await tester.pumpAndSettle();
    await tap(tester, 'Verify code');
  }

  List<String> posts() => [
    for (final request in gateway.requests)
      if (request.method == 'POST') request.url.path,
  ];

  testWidgets('Departure, arrival, code, handover and end of the route', (
    tester,
  ) async {
    await openDropOff(tester);
    expect(find.text('Drop-off details'), findsOneWidget);
    expect(
      find.text('#LF-20270110-0042 · RT-038 · Stop 2 of 2'),
      findsOneWidget,
    );
    expect(find.text('In transit'), findsOneWidget);
    expect(find.text('Salma Test'), findsOneWidget);
    expect(find.text('Call recipient'), findsOneWidget);
    expect(find.text('No special instructions'), findsOneWidget);

    await tap(tester, 'Start drop-off');
    await wait(tester, 2);
    expect(find.text('In transit'), findsOneWidget);
    await tap(tester, 'Arrived at drop-off');
    expect(find.text('Verify recipient'), findsOneWidget);
    await tester.enterText(find.byType(TextField), '482913');
    await tester.pumpAndSettle();
    await tap(tester, 'Verify code');

    // The code alone does not close the delivery.
    expect(find.text('Hand over the parcel'), findsOneWidget);
    expect(find.text('Delivery complete'), findsNothing);
    expect(gateway.dropOff['deliveredAt'], isNull);
    await tap(tester, 'Confirm delivery');

    expect(find.text('Delivery complete'), findsOneWidget);
    expect(find.text('Delivered'), findsOneWidget);
    expect(find.text(clockLabel(gateway.now)), findsOneWidget);
    expect(find.text('2 of 2 stops completed'), findsOneWidget);
    expect(find.text('No parcels on board'), findsOneWidget);
    expect(find.text('Your route is complete.'), findsOneWidget);
    expect(find.text('Call recipient'), findsNothing);
    expect(posts(), [
      '$missionPath/start-drop-off',
      '$dropOffPath/arrival',
      '$dropOffPath/verification',
      '$dropOffPath/confirmation',
    ]);
    expect(
      jsonDecode(
        gateway.requests
            .singleWhere((r) => r.url.path.endsWith('/verification'))
            .body,
      ),
      {'code': '482913'},
    );

    await tap(tester, 'View route');
    expect(find.text('2 of 2 stops completed'), findsOneWidget);
    await tap(tester, 'Home');
    expect(find.text('End shift'), findsOneWidget);
  });

  testWidgets('The next delivery follows the handover', (tester) async {
    gateway.missions.add({
      ...fixtures.mission,
      'deliveryId': 'b28a512b-7f91-44ac-8f07-c5e29e2db311',
      'reference': 'LF-20270110-0043',
      'status': 'ACKNOWLEDGED',
      'acknowledgedAt': '2027-01-10T12:02:00Z',
    });
    await verifyRecipient(tester);
    await tap(tester, 'Confirm delivery');
    expect(find.text('2 of 4 stops completed'), findsOneWidget);
    expect(find.text('Your route is complete.'), findsNothing);
    expect(find.text('View next stop'), findsOneWidget);
  });

  testWidgets('The departure is shown only once it is recorded', (
    tester,
  ) async {
    gateway.acceptsDepartures = false;
    await openDropOff(tester);
    await tap(tester, 'Start drop-off');
    await wait(tester, 2);
    expect(find.text('Starting drop-off...'), findsOneWidget);
    expect(find.text('Arrived at drop-off'), findsNothing);
    gateway.acceptDropOff(fixtures.deliveryId);
    await wait(tester, 2);
    expect(find.text('Arrived at drop-off'), findsOneWidget);
    expect(posts(), hasLength(1));
  });

  testWidgets('A refused departure gives its reason', (tester) async {
    await openDropOff(tester);
    gateway.intercept = (request) async =>
        request.url.path.endsWith('/start-drop-off')
        ? SimulatedDriverGateway.error(409, 'DELIVERY_INTERRUPTED')
        : gateway.answer(request);
    await tap(tester, 'Start drop-off');
    expect(find.textContaining('has not resumed yet'), findsOneWidget);
    expect(find.text('Start drop-off'), findsOneWidget);
  });

  testWidgets('A wrong code keeps the parcel with the driver', (tester) async {
    gateway.smsCode = '111111';
    await verifyRecipient(tester);
    expect(find.text('This code is not correct.'), findsOneWidget);
    expect(find.text('2'), findsOneWidget);
    expect(find.text('Confirm delivery'), findsNothing);
  });

  testWidgets('A verified recipient is found again when the screen reopens', (
    tester,
  ) async {
    await verifyRecipient(tester);
    await tester.tap(find.byType(BackButton));
    await tester.pumpAndSettle();
    expect(find.text('1 parcel on board · 2.5 kg'), findsOneWidget);
    await tap(tester, 'View stop');
    expect(find.text('Hand over the parcel'), findsOneWidget);
    expect(find.byType(TextField), findsNothing);
  });

  testWidgets('After a lost answer, the handover is shown or sent again', (
    tester,
  ) async {
    await verifyRecipient(tester);
    var lost = false;
    gateway.intercept = (request) async {
      final answer = gateway.answer(request);
      if (!request.url.path.endsWith('/confirmation') || lost) return answer;
      lost = true;
      throw http.ClientException('lost');
    };
    await tap(tester, 'Confirm delivery');
    expect(find.textContaining('Unable to reach the server.'), findsOneWidget);
    await tap(tester, 'Retry');
    expect(find.text('Delivery complete'), findsOneWidget);
    expect(find.text('2 of 2 stops completed'), findsOneWidget);
  });

  testWidgets('A parcel that must go back leaves the drop-off', (tester) async {
    await openDropOff(tester);
    gateway.missions.single['returnRequiredAt'] = '2027-01-11T11:50:00Z';
    await wait(tester, 30);
    expect(find.text('Assignment details'), findsOneWidget);
    expect(find.text('Start drop-off'), findsNothing);
    expect(find.text('Salma Test'), findsNothing);
  });

  testWidgets('Fits a narrow screen with a large text', (tester) async {
    tester.view
      ..physicalSize = const Size(320, 640)
      ..devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearAllTestValues);
    await verifyRecipient(tester);
    expect(find.text('Hand over the parcel'), findsOneWidget);
    await tap(tester, 'Confirm delivery');
    expect(find.text('Delivery complete'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
