import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/presentation/widgets/assigned_driver_card.dart';

import 'v2_fixtures.dart' as v2;

Future<List<Uri>> _show(
  WidgetTester tester,
  Map<String, dynamic> json, {
  Future<bool> Function()? result,
  double scale = 1,
}) async {
  final calls = <Uri>[];
  await tester.pumpWidget(
    MaterialApp(
      theme: AppTheme.light,
      home: Scaffold(
        body: Builder(
          builder: (context) => MediaQuery(
            data: MediaQuery.of(context)
                .copyWith(textScaler: TextScaler.linear(scale)),
            child: SingleChildScrollView(
              child: AssignedDriverCard(
                delivery: Delivery.fromJson(json),
                open: (uri) {
                  calls.add(uri);
                  return result?.call() ?? Future.value(true);
                },
              ),
            ),
          ),
        ),
      ),
    ),
  );
  return calls;
}

void main() {
  final contact = find.byTooltip('Contact driver');

  testWidgets('Pending has no driver and no contact action', (tester) async {
    // Even if a response carried a contact, Pending must not show it.
    await _show(tester, {...v2.requested, 'driver': v2.scheduled['driver']});
    expect(find.text('Not assigned yet'), findsOneWidget);
    expect(find.text('Youssef A.'), findsNothing);
    expect(contact, findsNothing);
  });

  testWidgets('Scheduled shows the driver and calls the number', (
    tester,
  ) async {
    final calls = await _show(tester, v2.scheduled);
    for (final text in ['Youssef A.', 'Renault Kangoo', '+212600000004']) {
      expect(find.text(text), findsOneWidget, reason: text);
    }
    await tester.tap(contact);
    await tester.pump();
    expect(calls.single.toString(), 'tel:+212600000004');
    expect(find.byType(SnackBar), findsNothing);
  });

  for (final delivery in [v2.pickingUp, v2.inTransit]) {
    testWidgets('${delivery['status']} keeps the contact action', (
      tester,
    ) async {
      await _show(tester, delivery);
      expect(find.text('Youssef A.'), findsOneWidget);
      expect(contact, findsOneWidget);
    });
  }

  testWidgets('The driver stays visible when the server forbids the contact', (
    tester,
  ) async {
    await _show(tester, {...v2.scheduled, 'allowedActions': <String>[]});
    expect(find.text('Youssef A.'), findsOneWidget);
    expect(contact, findsNothing);
  });

  testWidgets('A missing contact offers no action', (tester) async {
    await _show(tester, {...v2.scheduled, 'driver': null});
    expect(find.text('Driver assigned'), findsOneWidget);
    expect(find.text('Contact details are not available yet.'), findsOneWidget);
    expect(contact, findsNothing);
  });

  for (final (name, result) in <(String, Future<bool> Function())>[
    ('refused', () async => false),
    ('failing', () async => throw Exception('no phone')),
  ]) {
    testWidgets('A $name call gives the number to dial', (tester) async {
      await _show(tester, v2.scheduled, result: result);
      await tester.tap(contact);
      await tester.pump();
      expect(
        find.text('Could not start the call. Dial +212600000004.'),
        findsOneWidget,
      );
    });
  }

  testWidgets('Large text fits a narrow screen', (tester) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(320, 600);
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await _show(tester, v2.scheduled, scale: 2);
    expect(contact, findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
