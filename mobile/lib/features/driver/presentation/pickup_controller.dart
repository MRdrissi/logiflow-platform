import 'package:flutter/foundation.dart';

import '../data/driver_repository.dart';
import '../domain/mission.dart';
import '../domain/pickup.dart';

enum PickupCommand { start, arrive, resend, confirm }

/// DRV-04. The mission gives the departure, the pickup gives what follows.
/// Every step comes from the server, so the screen can be reopened at any time.
class PickupController extends ChangeNotifier {
  PickupController(this._repository, this._deliveryId);

  final DriverRepository _repository;
  final String _deliveryId;

  Mission? _mission;
  Pickup? _pickup;
  DriverFailure? _failure;
  PickupCommand? _command;
  bool _loading = false;
  int _generation = 0;
  bool _disposed = false;

  Mission? get mission => _mission;
  Pickup? get pickup => _pickup;

  /// Why the last read or command failed.
  DriverFailure? get failure => _failure;

  /// The command waiting for its answer.
  PickupCommand? get command => _command;
  bool get loading => _loading;

  bool get arrived => _pickup?.arrivedAt != null;
  bool get collected => _pickup?.collectedAt != null;
  bool get departed => arrived || _mission?.pickupStartedAt != null;

  /// The departure is asked for, but the client may have cancelled first.
  bool get awaitsDeparture => !departed && _mission?.awaitsDeparture == true;

  Future<void> refresh() async {
    if (_disposed || _command != null) return;
    _loading = true;
    _failure = null;
    notifyListeners();
    await _read(++_generation);
  }

  /// A temporary failure stays silent: the next check comes soon.
  Future<void> check() async {
    if (_disposed || _loading || _command != null || collected) return;
    await _read(_generation, silent: true);
  }

  Future<void> start() => _run(PickupCommand.start, () async {
    _mission = await _repository.startPickup(_deliveryId);
  });

  /// Also sends the code to the sender.
  Future<void> arrive() => _run(PickupCommand.arrive, () async {
    _pickup = await _repository.arriveAtPickup(_deliveryId);
  });

  Future<void> resend() => _run(PickupCommand.resend, () async {
    _pickup = await _repository.resendPickupCode(_deliveryId);
  });

  /// The same confirmation can be sent again after a lost answer.
  Future<void> confirm(String code) => _run(PickupCommand.confirm, () async {
    _pickup = await _repository.confirmPickup(_deliveryId, code);
  });

  Future<void> _run(PickupCommand command, Future<void> Function() send) async {
    if (_disposed || _command != null) return;
    // Any read still running is older than this command.
    final generation = ++_generation;
    _loading = false;
    _command = command;
    _failure = null;
    notifyListeners();
    try {
      await send();
    } on DriverException catch (error) {
      if (_disposed) return;
      _fail(error.failure);
      // A refusal means that the displayed state is out of date.
      if (error.statusCode == 409) await _read(generation, silent: true);
    }
    if (_disposed) return;
    _command = null;
    notifyListeners();
  }

  Future<void> _read(int generation, {bool silent = false}) async {
    try {
      final mission = await _repository.mission(_deliveryId);
      // A delivery that was removed no longer gives its pickup.
      final pickup = mission.isRemoved || mission.isClosed
          ? null
          : await _repository.pickup(_deliveryId);
      if (generation != _generation) return;
      _mission = mission;
      _pickup = pickup;
      // The reason of a refusal stays on screen.
      if (_failure?.isTemporary == true) _failure = null;
    } on DriverException catch (error) {
      if (generation != _generation) return;
      if (!silent || _losesAccess(error.failure)) _fail(error.failure);
    }
    _loading = false;
    notifyListeners();
  }

  void _fail(DriverFailure failure) {
    _failure = failure;
    if (!_losesAccess(failure)) return;
    _mission = null;
    _pickup = null;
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
