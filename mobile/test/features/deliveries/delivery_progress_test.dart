import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_progress.dart';

import 'v2_fixtures.dart' as v2;

Future<void> _show(
  WidgetTester tester,
  Map<String, dynamic> json, {
  List<String> events = const [],
  double scale = 1,
}) => tester.pumpWidget(
  MaterialApp(
    theme: AppTheme.light,
    home: Scaffold(
      body: Builder(
        builder: (context) => MediaQuery(
          data: MediaQuery.of(context)
              .copyWith(textScaler: TextScaler.linear(scale)),
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(32),
            child: DeliveryProgress(
              delivery: Delivery.fromJson(json),
              events: [
                for (final type in events)
                  DeliveryEvent.fromJson({'type': type}),
              ],
            ),
          ),
        ),
      ),
    ),
  ),
);

void _expectSteps(String steps) =>
    expect(find.bySemanticsLabel('Completed steps: $steps'), findsOneWidget);

void main() {
  for (final (json, steps, message) in [
    (v2.requested, 'Confirmed', 'Waiting for driver assignment.'),
    (v2.scheduled, 'Confirmed, Scheduled', 'A driver has been assigned'),
    (v2.pickingUp, 'Confirmed, Scheduled', 'on the way to the pickup'),
    (v2.inTransit, 'Confirmed, Scheduled, Picked up', 'on its way'),
    (
      v2.delivered,
      'Confirmed, Scheduled, Picked up, Delivered',
      'handed over to the recipient',
    ),
  ]) {
    testWidgets('${json['status']} checks only its completed steps', (
      tester,
    ) async {
      await _show(tester, json);
      _expectSteps(steps);
      expect(find.textContaining(message), findsOneWidget);
      // The flag of the last step gives way to a check at the handover.
      expect(
        find.byIcon(LucideIcons.flag),
        json == v2.delivered ? findsNothing : findsOneWidget,
      );
    });
  }

  for (final (name, json, events, steps) in [
    ('Cancelled when pending', v2.cancelled, <String>[], 'Confirmed'),
    (
      'Cancelled when scheduled',
      v2.cancelled,
      ['DeliveryCancelled', 'DeliveryAssigned'],
      'Confirmed, Scheduled',
    ),
    (
      'Failed at the pickup',
      v2.failed,
      ['DeliveryFailed', 'DeliveryPickupStarted', 'DeliveryAssigned'],
      'Confirmed, Scheduled',
    ),
    (
      'Failed after a return',
      v2.failed,
      ['DeliveryReturned', 'DeliveryCollected', 'DeliveryAssigned'],
      'Confirmed, Scheduled, Picked up',
    ),
  ]) {
    testWidgets('$name keeps the steps of its history', (tester) async {
      await _show(tester, json, events: events);
      _expectSteps(steps);
    });
  }

  for (final (alert, message) in [
    ('INTERRUPTED', 'Your driver had a problem. The delivery is on hold.'),
    ('ABSENCE', 'No one was available at the last stop. We will try again.'),
    ('DELAYED', 'Your delivery is running late.'),
    ('RETURN', 'The parcel is going back to the sender.'),
  ]) {
    testWidgets('$alert replaces the message of the status', (tester) async {
      await _show(tester, {...v2.inTransit, 'alert': alert});
      expect(find.text(message), findsOneWidget);
      expect(find.textContaining('on its way'), findsNothing);
      _expectSteps('Confirmed, Scheduled, Picked up');
    });
  }

  testWidgets('An unknown alert keeps the message of the status', (
    tester,
  ) async {
    await _show(tester, {...v2.inTransit, 'alert': 'LATER_VERSION'});
    expect(find.textContaining('on its way'), findsOneWidget);
  });

  testWidgets('Large text fits a narrow screen', (tester) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(320, 600);
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await _show(tester, {...v2.inTransit, 'alert': 'ABSENCE'}, scale: 2);
    expect(find.text('Picked up'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
