import 'dart:async';

import 'package:flutter/foundation.dart';

import '../data/delivery_repository.dart';
import '../domain/delivery.dart';
import '../domain/delivery_requests.dart';
import 'delivery_list_filters.dart';

enum DeliveryListPhase {
  idle,
  waitingForSearch,
  invalidSearch,
  loading,
  refreshing,
  loadingMore,
  ready,
  failed,
}

/// One controller per client list. Call refresh() when the screen opens.
class DeliveryListController extends ChangeNotifier {
  DeliveryListController(
    this._repository, {
    DeliveryListFilters? initialFilters,
    this.pageSize = 20,
    DateTime Function()? clock,
  }) : _filters = initialFilters ?? DeliveryListFilters(),
       _clock = clock ?? DateTime.now {
    RangeError.checkValueInInterval(pageSize, 1, 100, 'pageSize');
  }

  static const searchDelay = Duration(milliseconds: 300);
  final DeliveryRepository _repository;
  final DateTime Function() _clock;
  final int pageSize;

  DeliveryListFilters _filters;
  DeliveryListPhase _phase = DeliveryListPhase.idle;
  List<Delivery> _items = const [];
  int _totalElements = 0;
  int _nextPage = 0;
  late DateTime _asOf;
  DeliveryException? _error;
  int? _failedPage;
  Timer? _timer;
  int _generation = 0;
  bool _disposed = false;

  DeliveryListFilters get filters => _filters;
  DeliveryListPhase get phase => _phase;
  List<Delivery> get items => _items;
  int get totalElements => _totalElements;
  DeliveryException? get error => _error;
  bool get failedToLoadMore => (_failedPage ?? 0) > 0;
  bool get isEmpty => _phase == DeliveryListPhase.ready && _items.isEmpty;
  bool get canLoadMore =>
      !_disposed &&
      _phase == DeliveryListPhase.ready &&
      _items.length < _totalElements;

  void _clearResults() {
    _items = const [];
    _totalElements = 0;
    _nextPage = 0;
  }

  /// Invalidate the old request immediately, even during the debounce interval.
  void setSearch(String text) {
    if (_disposed) return;
    final term = text.trim();
    if (_phase != DeliveryListPhase.invalidSearch && term == _filters.search) {
      return;
    }
    _generation++;
    _timer?.cancel();
    _clearResults();
    _error = null;
    _failedPage = null;
    if (term.length > DeliveryListFilters.maxSearchLength) {
      _phase = DeliveryListPhase.invalidSearch;
    } else {
      _filters = _filters.withSearchOrTab(search: term);
      _phase = DeliveryListPhase.waitingForSearch;
      _timer = Timer(searchDelay, refresh);
    }
    notifyListeners();
  }

  Future<void> selectTab(DeliveryTab tab) async {
    if (_disposed || tab == _filters.tab) return;
    await applyFilters(_filters.withSearchOrTab(tab: tab));
  }

  Future<void> applyFilters(DeliveryListFilters filters) async {
    if (_disposed) return;
    _filters = filters;
    _clearResults();
    if (_phase == DeliveryListPhase.invalidSearch) {
      notifyListeners();
      return;
    }
    await refresh();
  }

  /// Keep the current rows visible until page zero has been replaced.
  Future<void> refresh() async {
    if (_disposed || _phase == DeliveryListPhase.invalidSearch) return;
    _timer?.cancel();
    await _load(0, _clock());
  }

  Future<void> loadMore() async {
    if (canLoadMore) await _load(_nextPage, _asOf);
  }

  Future<void> retry() async {
    final page = _failedPage;
    if (_disposed || page == null) return;
    if (page == 0) {
      await refresh();
    } else {
      await _load(page, _asOf);
    }
  }

  Future<void> _load(int page, DateTime asOf) async {
    final request = ++_generation;
    final query = _filters.toQuery(asOf: asOf, page: page, size: pageSize);
    _error = null;
    _failedPage = null;
    _phase = page > 0
        ? DeliveryListPhase.loadingMore
        : _items.isEmpty
        ? DeliveryListPhase.loading
        : DeliveryListPhase.refreshing;
    notifyListeners();
    if (request != _generation) return;

    try {
      final result = await _repository.list(query);
      if (request != _generation) return;
      _validate(result, page);

      // A concurrent insert or cancellation can shift offset-based pages.
      // Re-read page zero instead of mixing two different result sets.
      if (page > 0) {
        final known = _items.map((item) => item.id).toSet();
        if (result.totalElements != _totalElements ||
            result.content.any((item) => known.contains(item.id))) {
          await refresh();
          return;
        }
      }

      _items = page == 0
          ? result.content
          : List.unmodifiable([..._items, ...result.content]);
      _totalElements = result.totalElements;
      _nextPage = page + 1;
      _asOf = asOf;
      _phase = DeliveryListPhase.ready;
    } on DeliveryException catch (error) {
      if (request != _generation) return;
      final accessLost =
          error.failure == DeliveryFailure.unauthorized ||
          error.failure == DeliveryFailure.forbidden;
      if (accessLost) _clearResults();
      _error = error;
      _failedPage = accessLost ? 0 : page;
      _phase = DeliveryListPhase.failed;
    }
    if (request == _generation) notifyListeners();
  }

  void _validate(DeliveryPage result, int page) {
    final total = result.totalElements;
    final expectedCount = (total - page * pageSize).clamp(0, pageSize);
    if (result.page != page ||
        result.size != pageSize ||
        total < 0 ||
        result.totalPages != (total + pageSize - 1) ~/ pageSize ||
        result.content.length != expectedCount ||
        result.content.map((row) => row.id).toSet().length != expectedCount) {
      throw const DeliveryException(DeliveryFailure.invalidResponse);
    }
  }

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    _timer?.cancel();
    super.dispose();
  }
}
