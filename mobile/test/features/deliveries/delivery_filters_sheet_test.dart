import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';
import 'package:mobile/features/deliveries/presentation/delivery_list_filters.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_filters_sheet.dart';

void main() {
  final results = <DeliveryListFilters?>[];

  Future<void> open(
    WidgetTester tester, {
    DeliveryListFilters? initial,
    Size size = const Size(390, 844),
    double scale = 1,
  }) async {
    results.clear();
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = size;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        builder: (context, child) => MediaQuery(
          data: MediaQuery.of(context)
              .copyWith(textScaler: TextScaler.linear(scale)),
          child: child!,
        ),
        home: Scaffold(
          body: Center(
            child: Builder(
              builder: (context) => TextButton(
                onPressed: () async {
                  results.add(
                    await showDeliveryFilters(
                      context,
                      initial: initial ?? DeliveryListFilters(),
                    ),
                  );
                },
                child: const Text('Open'),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Open'));
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, Finder target) async {
    await tester.ensureVisible(target);
    await tester.pumpAndSettle();
    await tester.tap(target);
    await tester.pumpAndSettle();
  }

  bool canApply(WidgetTester tester) =>
      tester
          .widget<FilledButton>(
            find.widgetWithText(FilledButton, 'Apply filters'),
          )
          .onPressed !=
      null;

  bool checked(WidgetTester tester, String label) => tester
      .widget<CheckboxListTile>(find.widgetWithText(CheckboxListTile, label))
      .value!;

  Future<void> apply(WidgetTester tester) async {
    await tap(tester, find.text('Apply filters'));
    expect(results, hasLength(1));
    expect(find.text('Filters'), findsNothing);
  }

  testWidgets(
    'Default selection includes all statuses and sorts newest first',
    (tester) async {
      await open(tester);
      expect(checked(tester, 'All statuses'), isTrue);
      expect(checked(tester, 'Pending'), isFalse);
      expect(checked(tester, 'Cancelled'), isFalse);
      await apply(tester);
      expect(results.single!.hasAdvancedFilters, isFalse);
      expect(results.single!.period, DeliveryPeriod.allTime);
      expect(results.single!.ascending, isFalse);
    },
  );

  testWidgets(
    'Combines multiple statuses, period and order with the existing search and tab',
    (tester) async {
      final initial = DeliveryListFilters(
        tab: DeliveryTab.active,
        search: 'Rabat',
      );
      await open(tester, initial: initial);
      await tap(tester, find.text('Pending'));
      await tap(tester, find.text('Scheduled'));
      await tap(tester, find.text('Cancelled'));
      expect(checked(tester, 'All statuses'), isFalse);
      await tap(tester, find.text('Last 7 days'));
      await tap(tester, find.text('Oldest first'));
      expect(results, isEmpty);
      expect(initial.statuses, isEmpty);
      await apply(tester);
      final selected = results.single!;
      expect(selected.tab, DeliveryTab.active);
      expect(selected.search, 'Rabat');
      expect(selected.period, DeliveryPeriod.last7Days);
      expect(selected.ascending, isTrue);
      expect(selected.statuses, {
        DeliveryStatus.requested,
        DeliveryStatus.scheduled,
        DeliveryStatus.cancelled,
      });
    },
  );

  testWidgets(
    'All statuses and clearing the last checkbox both remove status restrictions',
    (tester) async {
      await open(
        tester,
        initial: DeliveryListFilters(statuses: {DeliveryStatus.requested}),
      );
      expect(checked(tester, 'Pending'), isTrue);
      await tap(tester, find.text('All statuses'));
      expect(checked(tester, 'Pending'), isFalse);
      await tap(tester, find.text('Cancelled'));
      await tap(tester, find.text('Cancelled'));
      expect(checked(tester, 'All statuses'), isTrue);
      await apply(tester);
      expect(results.single!.statuses, isEmpty);
    },
  );

  testWidgets('Reset clears advanced criteria only after Apply', (
    tester,
  ) async {
    final initial = DeliveryListFilters(
      tab: DeliveryTab.history,
      search: 'LF-42',
      statuses: {DeliveryStatus.cancelled},
      ascending: true,
      period: DeliveryPeriod.custom,
      fromDay: DateTime(2026, 12, 2),
      toDay: DateTime(2026, 12, 15),
    );
    await open(tester, initial: initial);
    await tap(tester, find.text('Reset'));
    expect(results, isEmpty);
    expect(initial.hasAdvancedFilters, isTrue);
    expect(find.byTooltip('Clear start date'), findsNothing);
    await apply(tester);
    final selected = results.single!;
    expect(selected.hasAdvancedFilters, isFalse);
    expect(selected.fromDay, isNull);
    expect(selected.toDay, isNull);
    expect(selected.tab, DeliveryTab.history);
    expect(selected.search, 'LF-42');
  });

  testWidgets('Back dismisses the draft without changing the applied filters', (
    tester,
  ) async {
    final initial = DeliveryListFilters(period: DeliveryPeriod.last7Days);
    await open(tester, initial: initial);
    await tap(tester, find.text('Last 30 days'));
    await tap(tester, find.text('Pending'));
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(results.single, isNull);
    expect(initial.period, DeliveryPeriod.last7Days);
    expect(initial.statuses, isEmpty);
  });

  testWidgets(
    'A custom range needs a boundary and presets clear obsolete dates',
    (tester) async {
      await open(
        tester,
        initial: DeliveryListFilters(
          period: DeliveryPeriod.custom,
          fromDay: DateTime(2026, 12, 1),
        ),
      );
      await tap(tester, find.byTooltip('Clear start date'));
      expect(canApply(tester), isFalse);
      expect(find.text('Choose a start date or an end date.'), findsOneWidget);
      await tap(tester, find.text('Last 30 days'));
      expect(canApply(tester), isTrue);
      await apply(tester);
      expect(results.single!.period, DeliveryPeriod.last30Days);
      expect(results.single!.fromDay, isNull);
      expect(results.single!.toDay, isNull);
    },
  );

  testWidgets(
    'Date picker rejects an inverted interval and accepts a single day',
    (tester) async {
      final day = DateTime(2026, 12, 15);
      await open(
        tester,
        initial: DeliveryListFilters(
          period: DeliveryPeriod.custom,
          fromDay: day,
        ),
      );
      await tap(tester, find.text('End date'));
      await tap(tester, find.text('12'));
      await tap(tester, find.text('OK'));
      expect(canApply(tester), isFalse);
      expect(
        find.text('The start date must be on or before the end date.'),
        findsOneWidget,
      );
      expect(results, isEmpty);
      await tap(tester, find.textContaining('End date ·'));
      await tap(tester, find.text('15'));
      await tap(tester, find.text('OK'));
      expect(canApply(tester), isTrue);
      await apply(tester);
      expect(results.single!.fromDay, day);
      expect(results.single!.toDay, day);
    },
  );

  testWidgets('Cancelling the picker preserves a one-sided end date', (
    tester,
  ) async {
    final end = DateTime(2026, 12, 20);
    await open(
      tester,
      initial: DeliveryListFilters(period: DeliveryPeriod.custom, toDay: end),
    );
    await tap(tester, find.text('Start date'));
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    await apply(tester);
    expect(results.single!.fromDay, isNull);
    expect(results.single!.toDay, end);
  });

  testWidgets(
    'A preset replaces custom dates without leaking them into the query',
    (tester) async {
      await open(
        tester,
        initial: DeliveryListFilters(
          period: DeliveryPeriod.custom,
          fromDay: DateTime(2026, 1, 1),
          toDay: DateTime(2026, 2, 1),
        ),
      );
      await tap(tester, find.text('All time'));
      await apply(tester);
      final params = results.single!
          .toQuery(asOf: DateTime(2026, 12, 20))
          .toQuery();
      expect(params.containsKey('createdFrom'), isFalse);
      expect(params.containsKey('createdTo'), isFalse);
    },
  );

  testWidgets(
    'Large text on a short screen keeps Apply reachable while scrolling',
    (tester) async {
      await open(tester, size: const Size(320, 430), scale: 2);
      expect(tester.takeException(), isNull);
      await tap(tester, find.text('Custom range'));
      expect(canApply(tester), isFalse);
      expect(tester.takeException(), isNull);
      await tap(tester, find.text('Last 7 days'));
      await tap(tester, find.text('Oldest first'));
      expect(find.text('Apply filters').hitTestable(), findsOneWidget);
      await apply(tester);
      expect(results.single!.ascending, isTrue);
      expect(results.single!.period, DeliveryPeriod.last7Days);
      expect(tester.takeException(), isNull);
    },
  );
}
