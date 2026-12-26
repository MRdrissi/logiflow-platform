import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';
import 'package:mobile/features/deliveries/presentation/delivery_list_filters.dart';

void main() {
  final asOf = DateTime(2026, 1, 3, 16, 30);

  String endOfDay(DateTime nextMidnight) {
    final second = nextMidnight.toUtc().subtract(const Duration(seconds: 1));
    return utcInstant(second).replaceFirst('Z', '.999999999Z');
  }

  test('All starts on page zero, newest first, without empty parameters', () {
    final filters = DeliveryListFilters(search: '   ');
    expect(filters.hasAdvancedFilters, isFalse);
    expect(filters.toQuery(asOf: asOf).toQuery(), {
      'page': '0',
      'size': '20',
      'tab': 'ALL',
      'sort': 'createdAt,desc',
    });
  });

  test('Combines tab, partial address, statuses, dates, sort and page', () {
    final filters = DeliveryListFilters(
      tab: DeliveryTab.active,
      search: '  SaLé  ',
      statuses: {DeliveryStatus.requested, DeliveryStatus.cancelled},
      period: DeliveryPeriod.custom,
      fromDay: DateTime(2025, 12, 30, 15),
      toDay: DateTime(2026, 1, 1, 9),
      ascending: true,
    );
    expect(filters.hasAdvancedFilters, isTrue);
    expect(filters.toQuery(asOf: asOf, page: 2, size: 10).toQuery(), {
      'page': '2',
      'size': '10',
      'tab': 'ACTIVE',
      'sort': 'createdAt,asc',
      'search': 'SaLé',
      'statuses': unorderedEquals(['REQUESTED', 'CANCELLED']),
      'createdFrom': utcInstant(DateTime(2025, 12, 30)),
      'createdTo': endOfDay(DateTime(2026, 1, 2)),
    });
  });

  test('A selected day includes its final nanosecond in local time', () {
    final filters = DeliveryListFilters(
      period: DeliveryPeriod.custom,
      fromDay: DateTime(2026, 3, 29, 20),
      toDay: DateTime(2026, 3, 29, 1),
    );
    final params = filters.toQuery(asOf: asOf).toQuery();
    expect(params['createdFrom'], utcInstant(DateTime(2026, 3, 29)));
    expect(params['createdTo'], endOfDay(DateTime(2026, 3, 30)));
  });

  test('Rejects reversed calendar days before requesting a page', () {
    expect(
      () => DeliveryListFilters(
        period: DeliveryPeriod.custom,
        fromDay: DateTime(2026, 1, 2),
        toDay: DateTime(2026, 1, 1),
      ),
      throwsArgumentError,
    );
  });

  test('Custom dates can be open on either side', () {
    final start = DeliveryListFilters(
      period: DeliveryPeriod.custom,
      fromDay: asOf,
    );
    final end = DeliveryListFilters(period: DeliveryPeriod.custom, toDay: asOf);
    final a = start.toQuery(asOf: asOf).toQuery();
    final b = end.toQuery(asOf: asOf).toQuery();
    expect(a['createdFrom'], utcInstant(DateTime(2026, 1, 3)));
    expect(a.containsKey('createdTo'), isFalse);
    expect(b.containsKey('createdFrom'), isFalse);
    expect(b['createdTo'], endOfDay(DateTime(2026, 1, 4)));
  });

  for (final (period, first) in [
    (DeliveryPeriod.last7Days, DateTime(2025, 12, 28)),
    (DeliveryPeriod.last30Days, DateTime(2025, 12, 5)),
  ]) {
    test(
      '${period.name} includes today and keeps the same dates across pages',
      () {
        final filters = DeliveryListFilters(
          period: period,
          fromDay: DateTime(2020),
        );
        for (final page in [0, 1]) {
          final params = filters
              .toQuery(asOf: asOf.toUtc(), page: page)
              .toQuery();
          expect(params['createdFrom'], utcInstant(first));
          expect(params['createdTo'], endOfDay(DateTime(2026, 1, 4)));
          expect(params['page'], '$page');
        }
      },
    );
  }

  test('Search limit applies after trimming', () {
    final term = 'x' * 400;
    expect(DeliveryListFilters(search: ' $term ').search, term);
    expect(() => DeliveryListFilters(search: '${term}x'), throwsArgumentError);
  });

  test('Status selection is a snapshot, independent of the draft sheet', () {
    final draft = {DeliveryStatus.cancelled};
    final filters = DeliveryListFilters(statuses: draft);
    draft.clear();
    expect(filters.statuses, {DeliveryStatus.cancelled});
    expect(() => filters.statuses.clear(), throwsUnsupportedError);
  });

  test('Changing tabs keeps filters and reset keeps the tab and search', () {
    final initial = DeliveryListFilters(
      statuses: {DeliveryStatus.cancelled},
      period: DeliveryPeriod.custom,
      toDay: asOf,
      ascending: true,
    );
    final changed = initial.withSearchOrTab(
      tab: DeliveryTab.history,
      search: ' LF-2 ',
    );
    expect(changed.statuses, initial.statuses);
    expect(changed.toDay, initial.toDay);
    expect(changed.ascending, isTrue);
    expect(initial.tab, DeliveryTab.all);
    expect(initial.search, isEmpty);
    final reset = changed.resetAdvanced();
    expect(reset.hasAdvancedFilters, isFalse);
    expect(reset.toQuery(asOf: asOf).toQuery(), {
      'page': '0',
      'size': '20',
      'tab': 'HISTORY',
      'search': 'LF-2',
      'sort': 'createdAt,desc',
    });
  });
}
