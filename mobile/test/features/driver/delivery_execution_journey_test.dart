import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/driver/presentation/screens/driver_home_screen.dart';

import 'driver_fixtures.dart' as fixtures;
import 'simulated_driver_gateway.dart';

/// US-04-06 in one session, with the simulated Gateway.
void main() {
  testWidgets('Route, pickup, network loss, drop-off and end of shift', (
    tester,
  ) async {
    final gateway = SimulatedDriverGateway()..now = DateTime.now().toUtc();

    Future<void> tap(String label) async {
      final finder = find.text(label).last;
      await tester.ensureVisible(finder);
      await tester.tap(finder);
      await tester.pumpAndSettle();
    }

    Future<void> wait(int seconds) async {
      await tester.pump(Duration(seconds: seconds));
      await tester.pumpAndSettle();
    }

    Future<void> enterCode(String code) async {
      await tester.enterText(find.byType(TextField), code);
      await tester.pumpAndSettle();
    }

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
    await tap('Start shift');
    await tap('#LF-20270110-0042');
    await tap('Acknowledge');
    await tap('View route');

    await tap('View stop');
    await tap('Start pickup');
    await wait(2);
    await tap('Arrived at pickup');
    await tap('Parcel matches the details');
    await tap('Continue to code');
    await enterCode('482913');
    await tap('Confirm pickup');
    expect(find.text('Pickup complete'), findsOneWidget);

    // The route stays readable without network, and nothing can be confirmed.
    await tap('Route');
    gateway.intercept = (_) => throw http.ClientException('offline');
    await wait(30);
    expect(find.text("You're offline"), findsOneWidget);
    expect(find.text('View stop'), findsNothing);
    await tap('Home');
    expect(find.text('1 of 2 stops completed'), findsOneWidget);
    gateway.intercept = null;
    await wait(30);

    // The recipient has another code than the sender.
    gateway.smsCode = '739204';
    await tap('View stop');
    await tap('Start drop-off');
    await wait(2);
    await tap('Arrived at drop-off');
    await enterCode('482913');
    await tap('Verify code');
    expect(find.text('This code is not correct.'), findsOneWidget);
    await enterCode('739204');
    await tap('Verify code');
    await tap('Confirm delivery');
    expect(find.text('Your route is complete.'), findsOneWidget);

    await tap('Home');
    expect(find.text('Delivered'), findsOneWidget);
    await tap('End shift');
    expect(find.text('Offline'), findsOneWidget);

    // Each command was sent once, in order.
    const mission = '/api/drivers/me/missions/${fixtures.deliveryId}';
    const delivery = '/api/deliveries/${fixtures.deliveryId}';
    expect(
      [
        for (final request in gateway.requests)
          if (request.method == 'POST') request.url.path,
      ],
      [
        '/api/drivers/me/shift/start',
        '$mission/acknowledge',
        '$mission/start-pickup',
        '$delivery/pickup/arrival',
        '$delivery/pickup/confirmation',
        '$mission/start-drop-off',
        '$delivery/drop-off/arrival',
        '$delivery/drop-off/verification',
        '$delivery/drop-off/verification',
        '$delivery/drop-off/confirmation',
        '/api/drivers/me/shift/end',
      ],
    );
  });
}
