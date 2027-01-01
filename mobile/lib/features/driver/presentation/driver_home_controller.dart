import 'package:flutter/material.dart';

import '../data/driver_repository.dart';
import '../domain/driver.dart';
import '../domain/incident.dart';
import '../domain/mission.dart';

/// DRV-01. The server decides every change of the shift.
class DriverHomeController extends ChangeNotifier {
  DriverHomeController(this._repository);

  final DriverRepository _repository;

  Driver? _driver;
  DriverFailure? _driverFailure;
  List<Mission>? _missions;
  DriverFailure? _missionsFailure;
  Incident? _incident;
  DriverFailure? _shiftFailure;
  bool _loading = false;
  bool _changingShift = false;
  int _generation = 0;
  bool _disposed = false;

  Driver? get driver => _driver;
  DriverFailure? get driverFailure => _driverFailure;

  /// Null until the first successful response: not the same as empty.
  List<Mission>? get missions => _missions;
  DriverFailure? get missionsFailure => _missionsFailure;

  /// The latest incident reported today, or the one that still leaves a parcel
  /// waiting for another driver.
  Incident? get incident {
    final latest = _incident;
    if (latest == null) return null;
    final followed =
        DateUtils.isSameDay(latest.reportedAt.toLocal(), DateTime.now()) ||
        latest.reason == IncidentReason.vehicleBreakdown &&
            latest.inCare(_missions ?? const []).isNotEmpty;
    return followed ? latest : null;
  }

  /// Why the last start or end of shift was not confirmed.
  DriverFailure? get shiftFailure => _shiftFailure;
  bool get loading => _loading;
  bool get changingShift => _changingShift;

  Future<void> refresh() {
    _shiftFailure = null;
    return _refresh();
  }

  /// Periodic read. It keeps the reason of a refused change of shift.
  Future<void> check() async {
    if (!_loading && !_changingShift) await _refresh();
  }

  /// The latest refresh replaces any older one still running.
  Future<void> _refresh() async {
    if (_disposed) return;
    final generation = ++_generation;
    _loading = true;
    notifyListeners();

    await Future.wait<void>([
      _load(generation, _repository.profile, (driver, failure) {
        if (driver != null) _accept(driver);
        _driverFailure = failure;
      }),
      _load(generation, _repository.missions, (missions, failure) {
        _missions = missions ?? _missions;
        _missionsFailure = failure;
      }),
      // Only a shortcut: a failure stays silent.
      _load(generation, _repository.incidents, (incidents, failure) {
        if (incidents != null) _incident = incidents.firstOrNull;
      }),
    ]);
    if (generation != _generation) return;
    _loading = false;
    notifyListeners();
  }

  Future<void> startShift() => _changeShift(_repository.startShift);

  Future<void> endShift() => _changeShift(_repository.endShift);

  Future<void> _changeShift(Future<Driver> Function() command) async {
    if (_disposed || _changingShift) return;
    _changingShift = true;
    _shiftFailure = null;
    notifyListeners();
    try {
      final driver = await command();
      if (_disposed) return;
      _accept(driver);
      _driverFailure = null;
    } on DriverException catch (error) {
      if (_disposed) return;
      _shiftFailure = error.failure;
      _clearIfAccessLost(error.failure);
    }
    _changingShift = false;
    notifyListeners();
    // A refusal means that the displayed state is out of date.
    if (_shiftFailure == DriverFailure.driverBusy ||
        _shiftFailure == DriverFailure.accountSuspended ||
        _shiftFailure == DriverFailure.parcelsAwaitingTransfer) {
      await _refresh();
    }
  }

  Future<void> _load<T>(
    int generation,
    Future<T> Function() read,
    void Function(T? value, DriverFailure? failure) apply,
  ) async {
    T? value;
    DriverFailure? failure;
    try {
      value = await read();
    } on DriverException catch (error) {
      failure = error.failure;
    }
    if (generation != _generation) return;
    apply(value, failure);
    if (failure != null) _clearIfAccessLost(failure);
    notifyListeners();
  }

  /// A read started before a change of shift can end after it.
  void _accept(Driver driver) {
    if (driver.version >= (_driver?.version ?? 0)) _driver = driver;
  }

  void _clearIfAccessLost(DriverFailure failure) {
    if (failure != DriverFailure.unauthorized &&
        failure != DriverFailure.forbidden &&
        failure != DriverFailure.profileNotFound) {
      return;
    }
    _generation++;
    _loading = false;
    _driver = null;
    _missions = null;
    _incident = null;
    _driverFailure = failure;
  }

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    super.dispose();
  }
}
