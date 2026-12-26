import 'package:flutter/foundation.dart';

import '../data/delivery_repository.dart';
import '../domain/delivery.dart';
import '../domain/delivery_requests.dart';

/// An empty result is meaningful only after a successful response.
@immutable
class DashboardSection {
  final List<Delivery> items;
  final bool loading;
  final DeliveryFailure? failure;
  final bool hasLoaded;

  const DashboardSection._({
    this.items = const [],
    this.loading = false,
    this.failure,
    this.hasLoaded = false,
  });

  bool get isEmpty => hasLoaded && items.isEmpty && !loading && failure == null;

  DashboardSection _pending() =>
      DashboardSection._(items: items, loading: true, hasLoaded: hasLoaded);

  DashboardSection _failed(DeliveryFailure reason) =>
      DashboardSection._(items: items, failure: reason, hasLoaded: hasLoaded);
}

/// CLI-01 uses the same authenticated repository as the full delivery list.
/// The server orders each section by creation date, newest first.
class DeliveryDashboardController extends ChangeNotifier {
  DeliveryDashboardController(this._repository);

  static const _activeQuery = DeliveryQuery(tab: DeliveryTab.active, size: 2);
  static const _historyQuery = DeliveryQuery(tab: DeliveryTab.history, size: 1);

  final DeliveryRepository _repository;
  DashboardSection _active = const DashboardSection._();
  DashboardSection _history = const DashboardSection._();
  int _generation = 0;
  bool _disposed = false;

  DashboardSection get active => _active;
  DashboardSection get history => _history;
  bool get loading => _active.loading || _history.loading;

  /// A refresh after creation must supersede any older, unfinished read.
  Future<void> refresh() => _start(loadActive: true, loadHistory: true);

  Future<void> retryFailed() async {
    if (loading) return;
    await _start(
      loadActive: _active.failure != null,
      loadHistory: _history.failure != null,
    );
  }

  Future<void> _start({
    required bool loadActive,
    required bool loadHistory,
  }) async {
    if (_disposed || (!loadActive && !loadHistory)) return;
    final generation = ++_generation;
    if (loadActive) _active = _active._pending();
    if (loadHistory) _history = _history._pending();
    notifyListeners();
    if (generation != _generation) return;

    await Future.wait<void>([
      if (loadActive) _load(_activeQuery, generation),
      if (loadHistory) _load(_historyQuery, generation),
    ]);
  }

  Future<void> _load(DeliveryQuery query, int generation) async {
    final isActive = query.tab == DeliveryTab.active;
    final previous = isActive ? _active : _history;
    final expected = isActive
        ? DeliveryStatus.requested
        : DeliveryStatus.cancelled;
    DashboardSection next;
    try {
      final page = await _repository.list(query);
      if (generation != _generation) return;
      final rows = page.content;
      final total = page.totalElements;
      if (page.page != 0 ||
          page.size != query.size ||
          total < 0 ||
          page.totalPages != (total + query.size - 1) ~/ query.size ||
          rows.length != total.clamp(0, query.size) ||
          rows.any((row) => row.status != expected) ||
          rows.map((row) => row.id).toSet().length != rows.length) {
        throw const DeliveryException(DeliveryFailure.invalidResponse);
      }
      next = DashboardSection._(items: rows, hasLoaded: true);
    } on DeliveryException catch (error) {
      if (generation != _generation) return;
      if (error.failure == DeliveryFailure.unauthorized ||
          error.failure == DeliveryFailure.forbidden) {
        // Invalidate the other response before clearing both cached sections.
        _generation++;
        _active = _history = DashboardSection._(failure: error.failure);
        notifyListeners();
        return;
      }
      next = previous._failed(error.failure);
    }

    if (isActive) {
      _active = next;
    } else {
      _history = next;
    }
    // A cancellation can occur between the two reads. A terminal status
    // takes precedence over a stale active row, in either response order.
    if (_history.items.isNotEmpty) {
      final cancelledId = _history.items.single.id;
      if (_active.items.any((item) => item.id == cancelledId)) {
        _active = DashboardSection._(
          items: List.unmodifiable(
            _active.items.where((item) => item.id != cancelledId),
          ),
          loading: _active.loading,
          failure: _active.failure,
          hasLoaded: _active.hasLoaded,
        );
      }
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
