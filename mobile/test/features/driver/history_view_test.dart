import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/driver/presentation/screens/driver_home_screen.dart';

import 'driver_fixtures.dart' as fixtures;
import 'simulated_driver_gateway.dart';

/// DRV-08, with the filters of the simulated Gateway.
void main() {
  late SimulatedDriverGateway gateway;
  final now = DateTime.now();

  /// The middle of a month, [months] before this one, at noon.
  DateTime past(int months) =>
      DateTime.utc(now.year, now.month - months, 15, 12);

  Json delivery(String reference, String outcome, DateTime endedAt) => {
    'type': 'DELIVERY',
    'deliveryId': fixtures.deliveryId,
    'reference': reference,
    'outcome': outcome,
    'endedAt': endedAt.toIso8601String(),
    'route': {'reference': 'RT-038', 'date': '2027-01-11'},
    'pickupCity': 'Rabat',
    'destinationCity': 'Salé',
    'completedStops': null,
  };

  setUp(() {
    gateway = SimulatedDriverGateway()
      ..history.addAll([
        delivery('LF-20270110-0042', 'TRANSFERRED', past(0)),
        {
          'type': 'ROUTE',
          'deliveryId': null,
          'reference': 'RT-036',
          'outcome': 'COMPLETED',
          'endedAt': past(1).toIso8601String(),
          'route': {'reference': 'RT-036', 'date': '2027-01-09'},
          'pickupCity': null,
          'destinationCity': null,
          'completedStops': 4,
        },
        delivery('LF-20270109-0012', 'FAILED', past(1)),
      ])
      ..historyDetails[fixtures.deliveryId] = {...fixtures.historyDetails}
      ..steps[fixtures.deliveryId] = [
        for (final (type, time) in [
          ('DeliveryInterrupted', '2027-01-11T10:21:00Z'),
          ('DeliveryCollected', '2027-01-11T10:08:00Z'),
          ('DeliveryFutureStep', '2027-01-11T10:07:00Z'),
          ('DeliveryAssigned', '2027-01-10T12:01:00Z'),
        ])
          {
            'type': type,
            'status': 'IN_TRANSIT',
            'version': 1,
            'occurredAt': time,
          },
      ];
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
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('History').last);
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, String label) async {
    final finder = find.text(label).last;
    await tester.ensureVisible(finder);
    await tester.tap(finder);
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

  Map<String, String> lastQuery() => gateway.requests
      .lastWhere((r) => r.url.path == '/api/drivers/me/history')
      .url
      .queryParameters;

  testWidgets('Lists the deliveries and the routes, newest first', (
    tester,
  ) async {
    await open(tester);
    expect(find.text('Youssef Test · My activity'), findsOneWidget);
    expect(find.text('Recent activity'), findsOneWidget);
    expect(find.text('#LF-20270110-0042'), findsOneWidget);
    expect(find.text('Transferred'), findsOneWidget);
    expect(find.text('RT-036'), findsOneWidget);
    expect(find.textContaining('4 stops completed'), findsOneWidget);
    expect(find.textContaining('Rabat → Salé'), findsNWidgets(2));
    expect(find.text('Reset filters'), findsNothing);
  });

  testWidgets('The criteria combine and can be reset', (tester) async {
    await open(tester);
    await tester.enterText(find.byType(TextField), ' 0012 ');
    await tester.pump(const Duration(milliseconds: 400));
    await tester.pumpAndSettle();
    expect(find.text('#LF-20270110-0042'), findsNothing);
    expect(find.text('#LF-20270109-0012'), findsOneWidget);

    await choose(tester, 'Outcome', 'Cancelled');
    expect(lastQuery(), containsPair('search', '0012'));
    expect(lastQuery(), containsPair('outcome', 'CANCELLED'));
    expect(find.text('No operation matches your filters.'), findsOneWidget);

    await tap(tester, 'Reset filters');
    expect(lastQuery().keys, unorderedEquals(['page', 'size']));
    expect(find.text('#LF-20270110-0042'), findsOneWidget);
    expect(find.text('All outcomes'), findsOneWidget);
    expect(find.text('0012'), findsNothing);
  });

  testWidgets('A period is a whole month', (tester) async {
    await open(tester);
    final context = tester.element(find.text('All dates'));
    final label = MaterialLocalizations.of(context)
        .formatMonthYear(DateTime(now.year, now.month - 1));
    await choose(tester, 'Period', label);
    final last = DateTime(now.year, now.month, 0);
    String two(int value) => value.toString().padLeft(2, '0');
    final month = '${last.year}-${two(last.month)}';
    expect(lastQuery(), containsPair('from', '$month-01'));
    expect(lastQuery(), containsPair('to', '$month-${two(last.day)}'));
    expect(find.text('#LF-20270110-0042'), findsNothing);
    expect(find.text('RT-036'), findsOneWidget);
  });

  testWidgets('The details are read only, and the list is found again', (
    tester,
  ) async {
    await open(tester);
    await choose(tester, 'Outcome', 'Transferred');
    await tap(tester, '#LF-20270110-0042');
    expect(find.text('Delivery details'), findsOneWidget);
    expect(find.text('11 Jan 2027 · RT-032'), findsOneWidget);
    expect(find.text('Collected in Rabat'), findsOneWidget);
    expect(find.text('Delivery interrupted'), findsOneWidget);
    expect(find.text('Assigned to you\n10 Jan 2027'), findsOneWidget);
    expect(find.textContaining('FutureStep'), findsNothing);
    expect(
      tester.getTopLeft(find.text('Delivery interrupted')).dy,
      lessThan(tester.getTopLeft(find.text('Collected in Rabat')).dy),
    );
    expect(find.text('Sara Amrani · RT-041'), findsOneWidget);
    expect(find.text('INC-014 · Vehicle breakdown'), findsOneWidget);
    expect(find.text('Read only · Contact details hidden'), findsOneWidget);
    expect(find.bySubtype<FilledButton>(), findsNothing);

    final count = gateway.requests.length;
    await tester.tap(find.byType(BackButton));
    await tester.pumpAndSettle();
    expect(find.text('#LF-20270110-0042'), findsOneWidget);
    expect(find.text('#LF-20270109-0012'), findsNothing);
    expect(gateway.requests, hasLength(count));
    expect(gateway.requests.every((r) => r.method == 'GET'), isTrue);
  });

  testWidgets('The steps can fail without hiding the details', (tester) async {
    await open(tester);
    gateway.intercept = (request) =>
        request.url.path.endsWith('/driver-history')
        ? throw http.ClientException('offline')
        : null;
    await tap(tester, '#LF-20270110-0042');
    expect(find.text('Sara Amrani · RT-041'), findsOneWidget);
    expect(
      find.text('Could not load the steps of this delivery.'),
      findsOneWidget,
    );
    gateway.intercept = null;
    await tap(tester, 'Retry');
    expect(find.text('Collected in Rabat'), findsOneWidget);
  });

  testWidgets('Shows more, without the same operation twice', (tester) async {
    gateway.history
      ..clear()
      ..addAll([
        for (var i = 0; i < 25; i++)
          delivery('LF-${100 + i}', 'COMPLETED', past(0)),
      ]);
    await open(tester);
    expect(find.text('#LF-119'), findsOneWidget);
    expect(find.text('#LF-120'), findsNothing);
    // A new operation moves the next page by one.
    gateway.history.insert(0, delivery('LF-099', 'COMPLETED', past(0)));
    await tap(tester, 'Show more');
    expect(find.text('#LF-119'), findsOneWidget);
    expect(find.text('#LF-124'), findsOneWidget);
    expect(find.text('Show more'), findsNothing);
  });

  testWidgets('An empty or unavailable history is explained', (tester) async {
    gateway
      ..history.clear()
      ..intercept = (request) => request.url.path == '/api/drivers/me/history'
          ? throw http.ClientException('offline')
          : null;
    await open(tester);
    expect(find.textContaining('Unable to reach the server'), findsOneWidget);
    expect(find.textContaining('No operation'), findsNothing);
    gateway.intercept = null;
    await tap(tester, 'Retry');
    expect(find.textContaining('No operation has ended yet'), findsOneWidget);
  });

  testWidgets('Fits a narrow screen with a large text', (tester) async {
    tester.view
      ..physicalSize = const Size(320, 568)
      ..devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    await open(tester);
    await tap(tester, '#LF-20270110-0042');
    await tester.ensureVisible(find.text('Read only · Contact details hidden'));
    expect(tester.takeException(), isNull);
  });
}
