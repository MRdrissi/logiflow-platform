import 'package:flutter/foundation.dart';

import '../data/driver_repository.dart';
import '../domain/driver_route.dart';
import '../domain/incident.dart';
import '../domain/mission.dart';

/// DRV-06, view A. Reads what can be reported, then sends one report.
class IncidentReportController extends ChangeNotifier {
  IncidentReportController(this._repository);

  /// An absence is accepted from this time after the arrival.
  static const absenceWait = Duration(minutes: 10);

  final DriverRepository _repository;

  List<Mission>? _missions;
  DriverRoute? _route;
  DriverFailure? _failure;
  IncidentReport? _unanswered;
  bool _loading = false;
  bool _sending = false;
  bool _disposed = false;

  /// Assignments still open. Null until the first successful response.
  List<Mission>? get missions => _missions;
  DriverRoute? get route => _route;
  DriverFailure? get failure => _failure;
  bool get loading => _loading;
  bool get sending => _sending;

  /// The last answer was lost: the report may be recorded. Only the same one can
  /// be sent again, otherwise there could be two incidents.
  bool get uncertain => _unanswered != null;

  /// The next stop of this delivery. Null when it has none, as in a transfer.
  StopType? stopOf(Mission mission) => mission.status == MissionStatus.incoming
      ? null
      : _route?.stops
            .where(
              (stop) =>
                  stop.deliveryId == mission.deliveryId &&
                  stop.status != StopStatus.completed,
            )
            .firstOrNull
            ?.type;

  DateTime? arrivalOf(Mission mission) => switch (stopOf(mission)) {
    StopType.pickup => mission.pickupReachedAt,
    StopType.dropOff => mission.dropOffReachedAt,
    StopType.parcelReturn => mission.returnReachedAt,
    null => null,
  };

  Future<void> load() async {
    if (_disposed || _loading || _sending) return;
    _loading = true;
    _failure = null;
    notifyListeners();
    await _read();
  }

  /// The arrival is recorded a few seconds after it is confirmed.
  Future<void> check() async {
    if (_disposed || _loading || _sending || uncertain) return;
    await _read(silent: true);
  }

  Future<void> _read({bool silent = false}) async {
    try {
      final missions = await _repository.missions();
      final route = await _repository.currentRoute();
      if (_disposed) return;
      _missions = [
        for (final mission in missions)
          if (mission.isOpen) mission,
      ];
      _route = route;
    } on DriverException catch (error) {
      if (_disposed) return;
      if (!silent) _failure = error.failure;
    }
    _loading = false;
    notifyListeners();
  }

  /// The incident, or null when [failure] tells why there is none.
  Future<Incident?> send(IncidentReport report) async {
    if (_disposed || _sending) return null;
    final sent = _unanswered ?? report;
    _sending = true;
    _failure = null;
    notifyListeners();
    Incident? incident;
    try {
      incident = await _repository.reportIncident(sent);
      _unanswered = null;
    } on DriverException catch (error) {
      _failure = error.failure;
      final answered = error.statusCode != null && error.statusCode! < 500;
      _unanswered = answered && !_unreadable(error) ? null : sent;
    }
    if (_disposed) return incident;
    _sending = false;
    notifyListeners();
    // A refusal means that the displayed state is out of date.
    if (_failure != null && !uncertain) await check();
    return incident;
  }

  /// Accepted by the server, but the body could not be read.
  static bool _unreadable(DriverException error) =>
      error.failure == DriverFailure.invalidResponse;

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }
}
