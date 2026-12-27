import 'package:flutter/foundation.dart';

import '../data/delivery_repository.dart';
import '../domain/delivery.dart';
import '../domain/delivery_requests.dart';

enum CancellationPhase {
  editing,
  reviewing,
  submitting,
  retryable,
  refreshRequired,
  completed,
}

/// CLI-07 owns one draft for the verified version opened from CLI-05.
/// A conflict goes back to the detail for a fresh read, never an automatic POST.
class DeliveryCancellationController extends ChangeNotifier {
  DeliveryCancellationController(this._repository, this.delivery);

  final DeliveryRepository _repository;
  final Delivery delivery;

  CancellationPhase _phase = CancellationPhase.editing;
  CancellationReason? _reason;
  String _comment = '';
  CancelDelivery? _command;
  DeliveryException? _error;
  Delivery? _cancelled;
  bool _disposed = false;

  CancellationPhase get phase => _phase;
  CancellationReason? get reason => _reason;
  String get comment => _comment;
  DeliveryException? get error => _error;
  Delivery? get cancelled => _cancelled;

  bool get busy => _phase == CancellationPhase.submitting;
  bool get needsRefresh => _phase == CancellationPhase.refreshRequired;
  bool get canEdit =>
      !_disposed && delivery.canCancel && _phase == CancellationPhase.editing;

  // Match the domain constructor's String.length check, including whitespace.
  String? get commentError {
    if (_comment.length > 500) {
      return 'Use at most 500 characters.';
    }
    if (_reason == CancellationReason.other && _comment.trim().isEmpty) {
      return 'Please describe your reason.';
    }
    return null;
  }

  bool get canContinue =>
      canEdit && _reason != null && commentError == null && _error == null;

  bool get canConfirm =>
      !_disposed &&
      _command != null &&
      (_phase == CancellationPhase.reviewing ||
          _phase == CancellationPhase.retryable);

  void selectReason(CancellationReason? value) {
    if (!canEdit || value == _reason) return;
    _reason = value;
    _error = null;
    notifyListeners();
  }

  void setComment(String value) {
    if (!canEdit || value == _comment) return;
    _comment = value;
    _error = null;
    notifyListeners();
  }

  /// Continue freezes the request but does not contact the server.
  bool beginReview() {
    if (!canContinue) return false;
    _command = CancelDelivery(delivery, _reason!, comment: _comment);
    _phase = CancellationPhase.reviewing;
    notifyListeners();
    return true;
  }

  /// Keep delivery, Back or dismiss before submission preserves the draft.
  /// Once a response is uncertain, the original command must remain intact.
  void keepEditing() {
    if (_disposed || _phase != CancellationPhase.reviewing) return;
    _command = null;
    _phase = CancellationPhase.editing;
    notifyListeners();
  }

  /// Called only by Confirm cancellation or an explicit retry.
  /// Only the winning invocation returns a result to the navigator.
  Future<Delivery?> confirm() async {
    if (!canConfirm) return null;
    final command = _command!;
    _phase = CancellationPhase.submitting;
    _error = null;
    notifyListeners();
    if (_disposed) return null;

    try {
      final result = await _repository.cancel(command);
      if (_disposed) return null;
      _cancelled = result;
      _command = null;
      _phase = CancellationPhase.completed;
      return result;
    } on DeliveryException catch (error) {
      if (_disposed) return null;
      _error = error;
      _phase = _afterFailure(error);
      if (_phase != CancellationPhase.retryable) {
        _command = null;
      }
      return null;
    } finally {
      if (!_disposed) notifyListeners();
    }
  }

  CancellationPhase _afterFailure(DeliveryException error) {
    // Also cover a 409 without a recognized machine-readable error code.
    if (error.statusCode == 409) return CancellationPhase.refreshRequired;
    return switch (error.failure) {
      DeliveryFailure.validation => CancellationPhase.editing,
      DeliveryFailure.network ||
      DeliveryFailure.invalidResponse => CancellationPhase.retryable,
      DeliveryFailure.unavailable => switch (error.statusCode) {
        null || 408 || 429 || >= 500 => CancellationPhase.retryable,
        _ => CancellationPhase.refreshRequired,
      },
      _ => CancellationPhase.refreshRequired,
    };
  }

  @override
  void dispose() {
    _disposed = true;
    _command = null;
    super.dispose();
  }
}
