import 'package:flutter/foundation.dart';

import '../data/driver_repository.dart';
import '../domain/driver_route.dart';
import '../domain/mission.dart';
import '../domain/transfer.dart';

/// Parcels to receive, added to the route and not acknowledged yet.
class RouteUpdate {
  const RouteUpdate(this.missions, this.transfers);

  final List<Mission> missions;

  /// By delivery.
  final Map<String, Transfer> transfers;

  /// The latest change.
  DateTime get at => missions
      .map((mission) => mission.assignedAt)
      .reduce((a, b) => a.isAfter(b) ? a : b);
}

/// DRV-03. Keeps the last synchronized routes in memory, so that the driver
/// can still read them without the network.
class RouteController extends ChangeNotifier {
  RouteController(this._repository);

  final DriverRepository _repository;

  /// By reference. The null key is the current route, null when none is planned.
  final _saved =
      <
        String?,
        ({DriverRoute? route, RouteUpdate? update, DateTime syncedAt})
      >{};
  String? _reference;
  DriverFailure? _failure;
  DriverFailure? _refusal;
  bool _loading = false;
  bool _acknowledging = false;
  int _generation = 0;
  bool _disposed = false;

  /// The route asked for. Null for the current one.
  String? get reference => _reference;

  /// The last synchronized version of the route asked for.
  DriverRoute? get route => _saved[_reference]?.route;

  /// No stop can be executed until it is acknowledged.
  RouteUpdate? get update => _saved[_reference]?.update;

  /// Null until the first successful response for this route.
  DateTime? get syncedAt => _saved[_reference]?.syncedAt;

  /// Why the last read failed. The saved route is then read only.
  DriverFailure? get failure => _failure;

  /// Why the last acknowledgement was not recorded.
  DriverFailure? get refusal => _refusal;
  bool get loading => _loading;
  bool get acknowledging => _acknowledging;

  Future<void> open(String? reference) {
    _reference = reference;
    return refresh();
  }

  Future<void> refresh() async {
    if (_disposed) return;
    _loading = true;
    _failure = null;
    _refusal = null;
    notifyListeners();
    await _read();
  }

  /// The server keeps the first acknowledgement: repeating it is safe.
  Future<void> acknowledgeUpdate() async {
    final missions = update?.missions;
    if (_disposed || _acknowledging || missions == null) return;
    _acknowledging = true;
    _refusal = null;
    notifyListeners();
    try {
      for (final mission in missions) {
        await _repository.acknowledgeUpdate(mission.deliveryId);
      }
    } on DriverException catch (error) {
      _refusal = error.failure;
    }
    if (_disposed) return;
    await _read();
    if (_disposed) return;
    _acknowledging = false;
    notifyListeners();
  }

  /// Periodic read: it also detects that the network is lost or back.
  Future<void> check() async {
    if (!_disposed && !_loading && !_acknowledging) await _read();
  }

  Future<void> _read() async {
    final generation = ++_generation;
    final reference = _reference;
    DriverRoute? route;
    RouteUpdate? update;
    DriverFailure? failure;
    try {
      route = reference == null
          ? await _repository.currentRoute()
          : await _repository.route(reference);
      update = await _pendingUpdate(route);
    } on DriverException catch (error) {
      failure = error.failure;
    }
    if (generation != _generation) return;
    _loading = false;
    _failure = failure;
    switch (failure) {
      case null:
        final synced = (route: route, update: update, syncedAt: DateTime.now());
        _saved[reference] = synced;
        if (route != null) _saved[route.reference] = synced;
      case DriverFailure.unauthorized ||
          DriverFailure.forbidden ||
          DriverFailure.profileNotFound:
        _saved.clear();
      case DriverFailure.routeNotFound:
        _saved.remove(reference);
      default:
    }
    notifyListeners();
  }

  /// Reads nothing more when every pickup is acknowledged.
  Future<RouteUpdate?> _pendingUpdate(DriverRoute? route) async {
    final changed = route?.stops.any(
      (stop) =>
          stop.type == StopType.pickup &&
          stop.status != StopStatus.completed &&
          !stop.acknowledged,
    );
    if (changed != true) return null;
    final missions = [
      for (final mission in await _repository.missions())
        if (mission.awaitsUpdate && mission.routeReference == route!.reference)
          mission,
    ];
    if (missions.isEmpty) return null;
    return RouteUpdate(missions, {
      for (final transfer in await _repository.transfers())
        if (transfer.role == TransferRole.receiver)
          transfer.deliveryId: transfer,
    });
  }

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    super.dispose();
  }
}
