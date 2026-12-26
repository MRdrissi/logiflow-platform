import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_list_card.dart';

import 'v2_fixtures.dart' as v2;

void main() {
  final requested = Delivery.fromJson(v2.requested);
  final cancelled = Delivery.fromJson(v2.cancelled);

  Future<void> show(
    WidgetTester tester,
    Delivery delivery, {
    bool expanded = false,
    double scale = 1,
    double width = 360,
    ValueChanged<Delivery>? onView,
  }) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = Size(width, 680);
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        home: Scaffold(
          body: MediaQuery(
            data: MediaQueryData(textScaler: TextScaler.linear(scale)),
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(16),
              child: StatefulBuilder(
                builder: (context, setState) => DeliveryListCard(
                  delivery: delivery,
                  expanded: expanded,
                  onToggle: () => setState(() => expanded = !expanded),
                  onViewDelivery: onView,
                ),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  testWidgets('Summary shows the public reference, route and pickup window', (
    tester,
  ) async {
    await show(tester, requested);
    expect(find.text('LF-20270110-0042'), findsOneWidget);
    expect(find.text('Pending'), findsOneWidget);
    expect(find.text('Rabat → Salé'), findsOneWidget);
    expect(find.textContaining('± 15 min'), findsOneWidget);
    expect(find.byIcon(LucideIcons.chevronRight), findsOneWidget);
    expect(find.text('Delivery price'), findsNothing);
    expect(find.text('View delivery'), findsNothing);
    expect(find.text(v2.id), findsNothing);
  });

  testWidgets('Expanding and collapsing never opens details', (tester) async {
    final opened = <Delivery>[];
    await show(tester, requested, onView: opened.add);
    await tester.tap(find.byIcon(LucideIcons.chevronRight));
    await tester.pumpAndSettle();
    expect(find.text('Avenue Mohammed V, Rabat'), findsOneWidget);
    expect(find.text('Avenue Hassan II, Salé'), findsOneWidget);
    expect(find.textContaining('± 15 min'), findsNWidgets(2));
    expect(find.text('35.00 MAD'), findsOneWidget);
    expect(find.text('View delivery'), findsOneWidget);
    expect(find.text('Amal Test'), findsNothing);
    expect(find.text('+212600000002'), findsNothing);
    expect(find.text('Call before arrival'), findsNothing);
    await tester.tap(find.byIcon(LucideIcons.chevronDown));
    await tester.pumpAndSettle();
    expect(find.text('View delivery'), findsNothing);
    expect(find.text('Rabat → Salé'), findsOneWidget);
    expect(opened, isEmpty);
  });

  testWidgets(
    'View delivery passes the selected cancelled delivery unchanged',
    (tester) async {
      final opened = <Delivery>[];
      await show(tester, cancelled, expanded: true, onView: opened.add);
      expect(find.text('Cancelled'), findsOneWidget);
      expect(find.text('Pending'), findsNothing);
      await tester.tap(find.text('View delivery'));
      await tester.pumpAndSettle();
      expect(opened.single, same(cancelled));
      expect(find.byIcon(LucideIcons.chevronDown), findsOneWidget);
    },
  );

  testWidgets('Navigation can be disabled while the parent opens details', (
    tester,
  ) async {
    await show(tester, requested, expanded: true);
    expect(
      tester.widget<FilledButton>(find.byType(FilledButton)).onPressed,
      isNull,
    );
    await tester.tap(find.byIcon(LucideIcons.chevronDown));
    await tester.pumpAndSettle();
    expect(find.text('Rabat → Salé'), findsOneWidget);
  });

  testWidgets(
    'An incomplete projection does not invent a schedule or a price',
    (tester) async {
      final legacy = Delivery.fromJson({
        'id': v2.id,
        'reference': 'LF-LEGACY',
        'status': 'REQUESTED',
        'createdAt': '2026-12-24T18:00:00Z',
      });
      await show(tester, legacy, expanded: true);
      expect(find.text('LF-LEGACY'), findsOneWidget);
      expect(find.text('Address unavailable'), findsNWidgets(2));
      expect(find.text('Time unavailable'), findsNWidgets(2));
      expect(find.text('Not available'), findsOneWidget);
      expect(find.textContaining('MAD'), findsNothing);
      expect(find.textContaining('± 15 min'), findsNothing);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('Same-city routes distinguish the two streets', (tester) async {
    final delivery = Delivery.fromJson({
      ...v2.requested,
      'destination': {
        'address': {
          'street': 'Rue Al Atlas',
          'city': 'Rabat',
          'countryCode': 'MA',
        },
      },
    });
    await show(tester, delivery);
    expect(
      find.text('Avenue Mohammed V, Rabat → Rue Al Atlas, Rabat'),
      findsOneWidget,
    );
  });

  testWidgets('Times use the local midpoint, including a date rollover', (
    tester,
  ) async {
    final center = DateTime(2027, 1, 11, 0, 5);
    final delivery = Delivery.fromJson({
      ...v2.requested,
      'pickup': {
        'timeWindow': {
          'startAt': center
              .subtract(const Duration(minutes: 15))
              .toUtc()
              .toIso8601String(),
          'endAt': center
              .add(const Duration(minutes: 15))
              .toUtc()
              .toIso8601String(),
        },
      },
    });
    await show(tester, delivery);
    final local = MaterialLocalizations.of(
      tester.element(find.byType(DeliveryListCard)),
    );
    final date = local.formatShortDate(center);
    final time = local.formatTimeOfDay(
      const TimeOfDay(hour: 0, minute: 5),
      alwaysUse24HourFormat: true,
    );
    expect(find.text('$date · $time ± 15 min'), findsOneWidget);
  });

  testWidgets('Displays both significant digits of the MAD fraction', (
    tester,
  ) async {
    final delivery = Delivery.fromJson({
      ...v2.requested,
      'price': {'amount': 58.05, 'currency': 'MAD'},
    });
    await show(tester, delivery, expanded: true);
    expect(find.text('58.05 MAD'), findsOneWidget);
  });

  testWidgets('Long addresses and large text fit a narrow layout', (
    tester,
  ) async {
    final delivery = Delivery.fromJson({
      ...v2.requested,
      'pickup': {
        'address': {
          'street': 'Boulevard Mohammed V ' * 5,
          'city': 'Rabat',
          'countryCode': 'MA',
        },
      },
    });
    final opened = <Delivery>[];
    await show(tester, delivery, scale: 2, width: 320, onView: opened.add);
    expect(tester.takeException(), isNull);
    await tester.tap(find.byIcon(LucideIcons.chevronRight));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    final view = find.text('View delivery');
    await tester.ensureVisible(view);
    await tester.pumpAndSettle();
    await tester.tap(view);
    await tester.pumpAndSettle();
    expect(opened.single, same(delivery));
    expect(tester.takeException(), isNull);
  });
}
