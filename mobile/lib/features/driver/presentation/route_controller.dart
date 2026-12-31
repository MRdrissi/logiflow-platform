import 'package:flutter/foundation.dart';

import '../data/driver_repository.dart';
import '../domain/driver_route.dart';

/// DRV-03. Keeps the last synchronized routes in memory, so that the driver
/// can still read them without the network.
class RouteController extends ChangeNotifier {
  RouteController(this._repository);

  final DriverRepository _repository;

  /// By reference. The null key is the current route, null when none is planned.
  final _saved = <String?, ({DriverRoute? route, DateTime syncedAt})>{};
  String? _reference;
  DriverFailure? _failure;
  bool _loading = false;
  int _generation = 0;
  bool _disposed = false;

  /// The route asked for. Null for the current one.
  String? get reference => _reference;

  /// The last synchronized version of the route asked for.
  DriverRoute? get route => _saved[_reference]?.route;

  /// Null until the first successful response for this route.
  DateTime? get syncedAt => _saved[_reference]?.syncedAt;

  /// Why the last read failed. The saved route is then read only.
  DriverFailure? get failure => _failure;
  bool get loading => _loading;

  Future<void> open(String? reference) {
    _reference = reference;
    return refresh();
  }

  Future<void> refresh() async {
    if (_disposed) return;
    _loading = true;
    _failure = null;
    notifyListeners();
    await _read();
  }

  /// Periodic read: it also detects that the network is lost or back.
  Future<void> check() async {
    if (!_disposed && !_loading) await _read();
  }

  Future<void> _read() async {
    final generation = ++_generation;
    final reference = _reference;
    DriverRoute? route;
    DriverFailure? failure;
    try {
      route = reference == null
          ? await _repository.currentRoute()
          : await _repository.route(reference);
    } on DriverException catch (error) {
      failure = error.failure;
    }
    if (generation != _generation) return;
    _loading = false;
    _failure = failure;
    switch (failure) {
      case null:
        final synced = (route: route, syncedAt: DateTime.now());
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

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    super.dispose();
  }
}
