import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/driver/presentation/driver_labels.dart';
import 'package:mobile/features/driver/presentation/screens/driver_home_screen.dart';

import 'driver_fixtures.dart' as fixtures;
import 'simulated_driver_gateway.dart';

/// US-03-06 in one session, with the simulated Gateway.
void main() {
  testWidgets('Shift, assignment, acknowledgement, removal, end of shift', (
    tester,
  ) async {
    final gateway = SimulatedDriverGateway()
      ..now = DateTime.now().toUtc()
      ..missions.clear();

    Future<void> tap(Finder finder) async {
      await tester.ensureVisible(finder);
      await tester.tap(finder);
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
    await tap(find.text('Start shift'));
    expect(find.text('Available'), findsOneWidget);

    // The system assigns a delivery: the driver returns to Home.
    gateway.missions.add({...fixtures.mission});
    await tap(find.text('Route'));
    await tap(find.text('Home'));
    await tap(find.text('#LF-20270110-0042'));
    expect(find.text('New assignment'), findsOneWidget);

    await tap(find.text('Acknowledge'));
    expect(
      find.text('Acknowledged at ${clockLabel(gateway.now)}'),
      findsOneWidget,
    );

    // The client cancels while the driver reads the assignment.
    gateway.removeMission(fixtures.deliveryId);
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.text('Cancelled by the client'), findsOneWidget);
    expect(find.text('View route'), findsNothing);

    await tap(find.text('View updated route'));
    expect(find.text('My route'), findsOneWidget);
    await tap(find.text('Home'));
    expect(find.text('Cancelled'), findsOneWidget);

    await tap(find.text('End shift'));
    expect(find.text('Offline'), findsOneWidget);

    // Each command was sent once.
    expect(
      gateway.requests
          .where((request) => request.method == 'POST')
          .map((request) => request.url.path),
      [
        '/api/drivers/me/shift/start',
        '/api/drivers/me/missions/${fixtures.deliveryId}/acknowledge',
        '/api/drivers/me/shift/end',
      ],
    );
  });
}
