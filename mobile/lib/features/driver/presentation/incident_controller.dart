import 'package:flutter/foundation.dart';

import '../data/driver_repository.dart';
import '../domain/incident.dart';

/// DRV-06, view B. Follows what the system decides after a report.
class IncidentController extends ChangeNotifier {
  IncidentController(this._repository, this._incident);

  final DriverRepository _repository;

  Incident _incident;
  List<IncidentOperation>? _inCare;
  DriverFailure? _failure;
  bool _loading = false;
  int _generation = 0;
  bool _disposed = false;

  Incident get incident => _incident;

  /// Parcels still on board. Null until the assignments are read.
  List<IncidentOperation>? get inCare => _inCare;
  DriverFailure? get failure => _failure;
  bool get loading => _loading;

  /// The system has not answered the report yet. `Other` has no answer.
  bool get undecided =>
      _incident.reason != IncidentReason.other &&
      _incident.timeline.length == 1;

  Future<void> refresh() async {
    if (_disposed) return;
    _loading = true;
    _failure = null;
    notifyListeners();
    await _read();
  }

  /// A temporary failure stays silent: the next check comes soon.
  Future<void> check() async {
    if (!_disposed && !_loading) await _read(silent: true);
  }

  Future<void> _read({bool silent = false}) async {
    final generation = ++_generation;
    try {
      final incident = await _repository.incident(_incident.id);
      final missions = await _repository.missions();
      if (generation != _generation) return;
      _incident = incident;
      _inCare = incident.inCare(missions);
      _failure = null;
    } on DriverException catch (error) {
      if (generation != _generation) return;
      if (!silent || !error.failure.isTemporary) _failure = error.failure;
    }
    _loading = false;
    notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    super.dispose();
  }
}
