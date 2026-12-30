import 'package:flutter/foundation.dart';

import '../data/driver_repository.dart';
import '../domain/mission.dart';

/// DRV-02. Starts from the mission of the list, then reads the latest one.
class MissionController extends ChangeNotifier {
  MissionController(this._repository, Mission mission)
    : _mission = mission,
      _deliveryId = mission.deliveryId;

  final DriverRepository _repository;
  final String _deliveryId;

  Mission? _mission;
  DriverFailure? _failure;
  bool _loading = false;
  bool _acknowledging = false;
  int _generation = 0;
  bool _disposed = false;

  /// Null once the driver has lost access to the mission.
  Mission? get mission => _mission;
  DriverFailure? get failure => _failure;
  bool get loading => _loading;
  bool get acknowledging => _acknowledging;

  Future<void> refresh() => _acknowledging ? Future.value() : _refresh();

  /// Detects a change until the mission is closed. A temporary failure stays
  /// silent: the next check comes soon.
  Future<void> check() async {
    if (_disposed ||
        _loading ||
        _acknowledging ||
        _mission?.isRemoved != false ||
        _mission?.isCompleted != false) {
      return;
    }
    final generation = _generation;
    try {
      final mission = await _repository.mission(_deliveryId);
      if (generation != _generation) return;
      _mission = mission;
      _failure = null;
    } on DriverException catch (error) {
      if (generation != _generation || !_losesAccess(error.failure)) return;
      _fail(error.failure);
    }
    notifyListeners();
  }

  Future<void> _refresh() async {
    if (_disposed) return;
    final generation = ++_generation;
    _loading = true;
    _failure = null;
    notifyListeners();
    Mission? mission;
    DriverFailure? failure;
    try {
      mission = await _repository.mission(_deliveryId);
    } on DriverException catch (error) {
      failure = error.failure;
    }
    // An acknowledgement sent in the meantime is more recent.
    if (generation != _generation) return;
    _loading = false;
    if (failure == null) {
      _mission = mission;
    } else {
      _fail(failure);
    }
    notifyListeners();
  }

  /// The server records the first acknowledgement only, so that a second
  /// attempt after a network failure is safe.
  Future<void> acknowledge() async {
    if (_disposed || _acknowledging || _mission?.canAcknowledge != true) return;
    _generation++;
    _loading = false;
    _acknowledging = true;
    _failure = null;
    notifyListeners();
    var removed = false;
    try {
      final mission = await _repository.acknowledge(_deliveryId);
      if (_disposed) return;
      _mission = mission;
    } on DriverException catch (error) {
      if (_disposed) return;
      removed = error.failure == DriverFailure.missionRemoved;
      _fail(error.failure);
    }
    _acknowledging = false;
    notifyListeners();
    if (!removed) return;
    // Show why the mission was removed. Without an answer, the older data
    // must not offer any action.
    await _refresh();
    if (_disposed || _failure == null) return;
    _mission = null;
    _failure = DriverFailure.missionRemoved;
    notifyListeners();
  }

  void _fail(DriverFailure failure) {
    _failure = failure;
    if (_losesAccess(failure)) _mission = null;
  }

  static bool _losesAccess(DriverFailure failure) =>
      failure == DriverFailure.unauthorized ||
      failure == DriverFailure.forbidden ||
      failure == DriverFailure.profileNotFound ||
      failure == DriverFailure.missionNotFound;

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    super.dispose();
  }
}
