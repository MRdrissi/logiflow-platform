import 'package:flutter/foundation.dart';

import '../data/delivery_repository.dart';
import '../domain/delivery.dart';

/// CLI-05 reads one resource by its internal ID. The list snapshot is never
/// used as proof of access or as the version for a cancellation.
class DeliveryDetailController extends ChangeNotifier {
  DeliveryDetailController(this._repository, this.deliveryId);

  final DeliveryRepository _repository;
  final String deliveryId;

  Delivery? _delivery;
  List<DeliveryEvent> _events = const [];
  DeliveryFailure? _detailError;
  DeliveryFailure? _historyError;
  bool _loadingDetail = false;
  bool _loadingHistory = false;
  bool _disposed = false;

  Delivery? get delivery => _delivery;
  List<DeliveryEvent> get events => _events;
  DeliveryFailure? get detailError => _detailError;
  DeliveryFailure? get historyError => _historyError;
  bool get loadingDetail => _loadingDetail;
  bool get loadingHistory => _loadingHistory;
  bool get busy => _loadingDetail || _loadingHistory;
  bool get canCancel =>
      !_disposed &&
      !busy &&
      _detailError == null &&
      _historyError != DeliveryFailure.invalidResponse &&
      (_delivery?.canCancel ?? false);

  Future<void> refresh() async {
    if (_disposed || busy) return;
    _detailError = null;
    _historyError = null;
    _loadingDetail = true;
    notifyListeners();
    if (_disposed) return;

    try {
      final current = await _repository.detail(deliveryId);
      if (_disposed) return;
      _delivery = current;
      _events = const [];
    } on DeliveryException catch (error) {
      if (_disposed) return;
      _loadingDetail = false;
      _failDetail(error.failure);
      notifyListeners();
      return;
    }

    _loadingDetail = false;
    await _readHistory();
  }

  /// A failed timeline can be retried without repeating a successful detail
  /// request. A version mismatch requires a fresh pair of reads.
  Future<void> retry() async {
    if (_disposed || busy) return;
    if (_detailError != null ||
        _historyError == DeliveryFailure.invalidResponse) {
      await refresh();
    } else if (_historyError != null && _delivery != null) {
      await _readHistory();
    }
  }

  Future<void> _readHistory() async {
    _loadingHistory = true;
    _historyError = null;
    notifyListeners();
    if (_disposed) return;

    try {
      final history = await _repository.history(deliveryId);
      if (_disposed) return;
      final ordered = _newestFirst(history.events);
      final version = _delivery!.version;
      final latest = ordered.firstOrNull;

      // A cancellation can land between the two GETs. Reconcile once
      // against the server, without looping or inferring a status locally.
      if (latest != null &&
          version != null &&
          latest.version != null &&
          latest.version! > version) {
        _loadingDetail = true;
        notifyListeners();
        if (_disposed) return;
        final updated = await _repository.detail(deliveryId);
        if (_disposed) return;
        _delivery = updated;
        _loadingDetail = false;
      }

      final current = _delivery!;
      if (latest != null &&
          ((latest.version != null &&
                  current.version != null &&
                  latest.version != current.version) ||
              (latest.status != null && latest.status != current.status))) {
        throw const DeliveryException(DeliveryFailure.invalidResponse);
      }
      _events = ordered;
    } on DeliveryException catch (error) {
      if (_disposed) return;
      if (_loadingDetail || _accessLost(error.failure)) {
        _failDetail(error.failure);
      } else {
        _historyError = error.failure;
        _events = const [];
      }
    } finally {
      _loadingDetail = false;
      _loadingHistory = false;
      if (!_disposed) notifyListeners();
    }
  }

  bool _accessLost(DeliveryFailure failure) =>
      failure == DeliveryFailure.unauthorized ||
      failure == DeliveryFailure.forbidden ||
      failure == DeliveryFailure.notFound;

  void _failDetail(DeliveryFailure failure) {
    _detailError = failure;
    _historyError = null;
    if (_accessLost(failure)) {
      _delivery = null;
      _events = const [];
    }
  }

  // Aggregate versions define the order. For older records with no version
  // use timestamps when complete, otherwise preserve the server's order.
  List<DeliveryEvent> _newestFirst(List<DeliveryEvent> source) {
    final rows = source.toList();
    if (rows.every((event) => event.version != null)) {
      final versions = <int>{};
      for (final event in rows) {
        final version = event.version!;
        if (version < 1 || !versions.add(version)) {
          throw const DeliveryException(DeliveryFailure.invalidResponse);
        }
      }
      rows.sort((a, b) => b.version!.compareTo(a.version!));
    } else if (rows.every((event) => event.occurredAt != null)) {
      rows.sort((a, b) => b.occurredAt!.compareTo(a.occurredAt!));
    }
    return List.unmodifiable(rows);
  }

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }
}
