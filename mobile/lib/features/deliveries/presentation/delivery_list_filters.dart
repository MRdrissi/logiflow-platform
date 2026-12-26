import '../domain/delivery.dart';
import '../domain/delivery_requests.dart';

enum DeliveryPeriod { allTime, last7Days, last30Days, custom }

/// Calendar dates are selected in the device's local time zone.
/// Relative periods are resolved once per refresh, not once per page.
class DeliveryListFilters {
  static const maxSearchLength = 400;

  final DeliveryTab tab;
  final String search;
  final Set<DeliveryStatus> statuses;
  final DeliveryPeriod period;
  final DateTime? fromDay;
  final DateTime? toDay;
  final bool ascending;

  DeliveryListFilters({
    this.tab = DeliveryTab.all,
    String search = '',
    Set<DeliveryStatus> statuses = const {},
    this.period = DeliveryPeriod.allTime,
    DateTime? fromDay,
    DateTime? toDay,
    this.ascending = false,
  }) : search = search.trim(),
       statuses = Set.unmodifiable(statuses),
       fromDay = period == DeliveryPeriod.custom ? _day(fromDay) : null,
       toDay = period == DeliveryPeriod.custom ? _day(toDay) : null {
    if (this.search.length > maxSearchLength) {
      throw ArgumentError('Search text exceeds $maxSearchLength characters');
    }
    final start = this.fromDay;
    final end = this.toDay;
    if (start != null && end != null && start.isAfter(end)) {
      throw ArgumentError('Start date must not follow end date');
    }
  }

  static DateTime? _day(DateTime? value) =>
      value == null ? null : DateTime(value.year, value.month, value.day);

  bool get hasAdvancedFilters =>
      statuses.isNotEmpty || period != DeliveryPeriod.allTime || ascending;

  DeliveryListFilters withSearchOrTab({String? search, DeliveryTab? tab}) =>
      DeliveryListFilters(
        tab: tab ?? this.tab,
        search: search ?? this.search,
        statuses: statuses,
        period: period,
        fromDay: fromDay,
        toDay: toDay,
        ascending: ascending,
      );

  /// Reset the filter sheet without erasing the search bar or leaving the tab.
  DeliveryListFilters resetAdvanced() =>
      DeliveryListFilters(tab: tab, search: search);

  /// Pass the same [asOf] for every page in one result set.
  DeliveryQuery toQuery({required DateTime asOf, int page = 0, int size = 20}) {
    final today = asOf.toLocal();
    final days = switch (period) {
      DeliveryPeriod.last7Days => 7,
      DeliveryPeriod.last30Days => 30,
      _ => null,
    };
    final first = days == null
        ? fromDay
        : DateTime(today.year, today.month, today.day - days + 1);
    final last = days == null ? toDay : today;
    // The next local midnight can be 23 or 25 hours after the previous one.
    final nextMidnight = last == null
        ? null
        : DateTime(last.year, last.month, last.day + 1).toUtc();

    return _CalendarQuery(
      page: page,
      size: size,
      tab: tab,
      search: search.isEmpty ? null : search,
      statuses: statuses,
      createdFrom: first?.toUtc(),
      createdTo: nextMidnight?.subtract(const Duration(milliseconds: 1)),
      ascending: ascending,
    );
  }
}

/// The API compares against an inclusive Oracle TIMESTAMP(9). Flutter Web
/// represents milliseconds, so include the remaining fraction on the wire.
class _CalendarQuery extends DeliveryQuery {
  const _CalendarQuery({
    required super.page,
    required super.size,
    required super.tab,
    required super.search,
    required super.statuses,
    required super.createdFrom,
    required super.createdTo,
    required super.ascending,
  });

  @override
  Map<String, dynamic> toQuery() {
    final params = super.toQuery();
    final end = params['createdTo'] as String?;
    if (end != null) {
      params['createdTo'] = end.replaceFirst('.999Z', '.999999999Z');
    }
    return params;
  }
}
