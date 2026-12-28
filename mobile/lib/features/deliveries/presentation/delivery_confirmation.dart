import 'package:flutter/foundation.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';

/// One controller per reviewed quote. Only an explicit action calls confirm().
class DeliveryConfirmation extends ChangeNotifier {
  final DeliveryRepository _repository;
  final DeliveryQuote quote;

  DeliveryConfirmation(this._repository, this.quote);

  bool _busy = false;
  bool _disposed = false;
  Delivery? _created;
  DeliveryException? _error;

  bool get busy => _busy;
  Delivery? get created => _created;
  DeliveryException? get error => _error;

  bool get needsNewQuote => _error?.failure == DeliveryFailure.requote;

  bool get canConfirm {
    if (_disposed || _busy || _created != null) return false;
    return switch (_error?.failure) {
      null ||
      DeliveryFailure.network ||
      DeliveryFailure.unavailable ||
      DeliveryFailure.invalidResponse => true,
      _ => false,
    };
  }

  /// Only the successful call returns a result, so the UI navigates once.
  Future<Delivery?> confirm() async {
    if (!canConfirm) return null;

    _busy = true;
    _error = null;
    notifyListeners();

    try {
      // Keep the original quote and its Idempotency-Key on every retry.
      final delivery = await _repository.create(quote);
      _created = delivery;
      return delivery;
    } on DeliveryException catch (error) {
      _error = error;
      return null;
    } finally {
      _busy = false;
      if (!_disposed) notifyListeners();
    }
  }

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }
}
