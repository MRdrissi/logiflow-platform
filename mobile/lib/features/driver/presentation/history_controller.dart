import 'package:flutter/foundation.dart';

import '../data/driver_repository.dart';
import '../domain/driver_history.dart';

/// DRV-08, view A. Kept in memory only, and erased with the session.
class HistoryController extends ChangeNotifier {
  HistoryController(this._repository);

  final DriverRepository _repository;

  HistoryFilter _filter = const HistoryFilter();
  List<HistoryEntry>? _entries;
  DriverFailure? _failure;
  bool _loading = false;
  bool _hasMore = false;
  int _page = 0;
  int _generation = 0;
  bool _disposed = false;

  HistoryFilter get filter => _filter;

  /// Null until the first successful response for these criteria.
  List<HistoryEntry>? get entries => _entries;
  DriverFailure? get failure => _failure;
  bool get loading => _loading;
  bool get hasMore => _hasMore;

  Future<void> apply(HistoryFilter filter) {
    _filter = filter;
    _entries = null;
    _hasMore = false;
    return refresh();
  }

  Future<void> refresh() => _read(0);

  Future<void> loadMore() async {
    if (_hasMore && !_loading) await _read(_page + 1);
  }

  Future<void> _read(int page) async {
    if (_disposed) return;
    final generation = ++_generation;
    _loading = true;
    _failure = null;
    notifyListeners();
    HistoryPage? result;
    DriverFailure? failure;
    try {
      result = await _repository.history(_filter, page: page);
    } on DriverException catch (error) {
      failure = error.failure;
    }
    if (generation != _generation) return;
    _loading = false;
    _failure = failure;
    if (result != null) {
      final before = page == 0 ? const <HistoryEntry>[] : _entries!;
      // An operation that ends between two pages moves the next ones.
      final known = {for (final entry in before) entry.reference};
      _entries = [
        ...before,
        for (final entry in result.entries)
          if (!known.contains(entry.reference)) entry,
      ];
      _page = page;
      _hasMore = !result.isLast;
    } else if (failure == DriverFailure.unauthorized ||
        failure == DriverFailure.forbidden ||
        failure == DriverFailure.profileNotFound) {
      _entries = null;
      _hasMore = false;
    }
    notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    super.dispose();
  }
}
