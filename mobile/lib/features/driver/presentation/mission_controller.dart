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
    // Show why the mission was removed.
    if (removed) await _refresh();
  }

  void _fail(DriverFailure failure) {
    _failure = failure;
    if (failure == DriverFailure.unauthorized ||
        failure == DriverFailure.forbidden ||
        failure == DriverFailure.profileNotFound ||
        failure == DriverFailure.missionNotFound) {
      _mission = null;
    }
  }

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    super.dispose();
  }
}
