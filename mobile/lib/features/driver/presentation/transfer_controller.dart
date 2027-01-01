import 'package:flutter/foundation.dart';

import '../../deliveries/domain/delivery.dart';
import '../data/driver_repository.dart';
import '../domain/mission.dart';
import '../domain/transfer.dart';

/// DRV-07. Follows one transfer until the delivery goes on.
class TransferController extends ChangeNotifier {
  TransferController(this._repository, this._deliveryId, this.role);

  final DriverRepository _repository;
  final String _deliveryId;
  final TransferRole role;

  Transfer? _transfer;
  DeliveryEvent? _resumption;
  DriverFailure? _failure;
  DriverFailure? _refusal;
  bool _ended = false;
  bool _loading = false;
  bool _confirming = false;
  int _generation = 0;
  bool _disposed = false;

  /// The last version read, also after the end.
  Transfer? get transfer => _transfer;

  /// The new forecast and its delay. Null until the delivery has resumed.
  DeliveryEvent? get resumption => _resumption;

  /// Why the last read failed.
  DriverFailure? get failure => _failure;

  /// Why the last confirmation was not recorded.
  DriverFailure? get refusal => _refusal;

  /// This driver no longer takes part: the parcel was received by the other one,
  /// or another receiver was chosen.
  bool get ended => _ended;
  bool get loading => _loading;
  bool get confirming => _confirming;

  /// The receipt needs the handover first.
  bool get canConfirm =>
      !_ended &&
      _transfer?.status ==
          (role == TransferRole.sender
              ? TransferStatus.awaitingHandover
              : TransferStatus.awaitingReceipt);

  bool get received => role == TransferRole.receiver && _receivedAt != null;
  bool get resumed => received && _transfer?.resumedAt != null;
  DateTime? get _receivedAt => _transfer?.receivedAt;

  /// Nothing else can change.
  bool get _closed => _ended || resumed && _resumption != null;

  Future<void> refresh() async {
    if (_disposed || _confirming) return;
    _loading = true;
    _failure = null;
    _refusal = null;
    notifyListeners();
    await _read();
  }

  /// A temporary failure stays silent: the next check comes soon.
  Future<void> check() async {
    if (_disposed || _loading || _confirming || _closed) return;
    await _read(silent: true);
  }

  /// Repeating a confirmation is safe: the first one counts.
  Future<void> confirm() async {
    if (_disposed || _confirming || !canConfirm) return;
    _generation++;
    _loading = false;
    _confirming = true;
    _failure = null;
    _refusal = null;
    notifyListeners();
    try {
      final transfer = role == TransferRole.sender
          ? await _repository.confirmHandover(_deliveryId)
          : await _repository.confirmReceipt(_deliveryId);
      if (_disposed) return;
      _transfer = transfer;
    } on DriverException catch (error) {
      if (_disposed) return;
      _refusal = error.failure;
    }
    _confirming = false;
    notifyListeners();
    // A refusal means that the displayed state is out of date.
    await _read(silent: true);
  }

  Future<void> _read({bool silent = false}) async {
    final generation = ++_generation;
    Transfer? transfer;
    DeliveryEvent? resumption;
    DriverFailure? failure;
    try {
      transfer = await _latest();
      if (transfer?.resumedAt != null) resumption = await _forecast();
    } on DriverException catch (error) {
      failure = error.failure;
    }
    if (generation != _generation) return;
    _loading = false;
    if (failure != null) {
      if (!silent || !failure.isTemporary) _failure = failure;
    } else {
      _failure = null;
      _ended = transfer == null;
      _transfer = transfer ?? _transfer;
      _resumption = resumption ?? _resumption;
    }
    notifyListeners();
  }

  /// A completed transfer leaves the list. The receiver then repeats the
  /// confirmation, to know when the delivery resumes.
  Future<Transfer?> _latest() async {
    if (!received) {
      final transfers = await _repository.transfers();
      final open = transfers
          .where((t) => t.deliveryId == _deliveryId && t.role == role)
          .firstOrNull;
      if (open != null || role == TransferRole.sender) return open;
      // The answer to the confirmation may have been lost.
      final mission = await _repository.mission(_deliveryId);
      if (mission.status != MissionStatus.acknowledged) return null;
    }
    try {
      return await _repository.confirmReceipt(_deliveryId);
    } on DriverException catch (error) {
      if (error.failure == DriverFailure.transferNotFound) return null;
      rethrow;
    }
  }

  Future<DeliveryEvent?> _forecast() async =>
      (await _repository.deliverySteps(_deliveryId))
          .where((step) => step.type == 'DeliveryResumed')
          .firstOrNull;

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    super.dispose();
  }
}
