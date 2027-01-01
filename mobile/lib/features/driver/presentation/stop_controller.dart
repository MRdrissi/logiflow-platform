import 'package:flutter/foundation.dart';

import '../data/driver_repository.dart';
import '../domain/mission.dart';
import '../domain/stop_details.dart';

enum StopCommand { start, arrive, resend, submitCode, handOver }

/// One stop, from the departure to its end. The mission gives the departure, the
/// details give what follows. Every step comes from the server, so the screen can
/// be reopened at any time.
abstract class StopController<D extends StopDetails> extends ChangeNotifier {
  StopController(this.repository, this.deliveryId);

  @protected
  final DriverRepository repository;
  @protected
  final String deliveryId;

  Mission? _mission;
  D? _details;
  DriverFailure? _failure;
  StopCommand? _command;
  bool _loading = false;
  int _generation = 0;
  bool _disposed = false;

  Mission? get mission => _mission;
  D? get details => _details;

  /// Why the last read or command failed.
  DriverFailure? get failure => _failure;

  /// The command waiting for its answer.
  StopCommand? get command => _command;
  bool get loading => _loading;

  bool get arrived => _details?.arrivedAt != null;
  bool get departed;

  /// The departure is asked for, but the system has not recorded it yet.
  bool get awaitsDeparture;
  bool get done;

  /// The driver no longer has this stop: the mission explains why.
  bool get withdrawn => _mission != null && isWithdrawn(_mission!);

  @protected
  bool isWithdrawn(Mission mission);
  @protected
  Future<D> read();
  @protected
  Future<Mission> sendStart();
  @protected
  Future<D> sendArrival();
  @protected
  Future<D> sendResend();
  @protected
  Future<D> sendCode(String code);

  Future<void> refresh() async {
    if (_disposed || _command != null) return;
    _loading = true;
    _failure = null;
    notifyListeners();
    await _read(++_generation);
  }

  /// A temporary failure stays silent: the next check comes soon.
  Future<void> check() async {
    if (_disposed || _loading || _command != null || done) return;
    await _read(_generation, silent: true);
  }

  Future<void> start() => _run(StopCommand.start, () async {
    _mission = await sendStart();
  });

  /// Also sends the code by SMS.
  Future<void> arrive() => run(StopCommand.arrive, sendArrival);

  Future<void> resend() => run(StopCommand.resend, sendResend);

  /// The same code can be sent again after a lost answer.
  Future<void> submitCode(String code) =>
      run(StopCommand.submitCode, () => sendCode(code));

  @protected
  Future<void> run(StopCommand command, Future<D> Function() send) =>
      _run(command, () async => _details = await send());

  Future<void> _run(StopCommand command, Future<void> Function() send) async {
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
      final mission = await repository.mission(deliveryId);
      final details = isWithdrawn(mission) ? null : await read();
      if (generation != _generation) return;
      _mission = mission;
      _details = details;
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
    _details = null;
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

/// DRV-04. The client may still cancel until the departure is recorded.
class PickupController extends StopController<Pickup> {
  PickupController(super.repository, super.deliveryId);

  @override
  bool get departed => arrived || mission?.pickupStartedAt != null;
  @override
  bool get awaitsDeparture => !departed && mission?.awaitsDeparture == true;
  @override
  bool get done => details?.collectedAt != null;

  @override
  bool isWithdrawn(Mission mission) => mission.isRemoved || mission.isClosed;
  @override
  Future<Pickup> read() => repository.pickup(deliveryId);
  @override
  Future<Mission> sendStart() => repository.startPickup(deliveryId);
  @override
  Future<Pickup> sendArrival() => repository.arriveAtPickup(deliveryId);
  @override
  Future<Pickup> sendResend() => repository.resendPickupCode(deliveryId);
  @override
  Future<Pickup> sendCode(String code) =>
      repository.confirmPickup(deliveryId, code);
}

/// DRV-06. The code of the sender ends the return. Nothing here closes the
/// delivery: the system does it once the parcel is given back.
class ReturnController extends StopController<ParcelReturn> {
  ReturnController(super.repository, super.deliveryId);

  @override
  bool get departed =>
      arrived || details?.startedAt != null || mission?.returnStartedAt != null;
  @override
  bool get awaitsDeparture => !departed && mission?.returnRequestedAt != null;
  @override
  bool get done => details?.returnedAt != null;

  /// A failed mission stays here, to show the return after a lost answer.
  @override
  bool isWithdrawn(Mission mission) => mission.isRemoved;
  @override
  Future<ParcelReturn> read() => repository.parcelReturn(deliveryId);
  @override
  Future<Mission> sendStart() => repository.startReturn(deliveryId);
  @override
  Future<ParcelReturn> sendArrival() => repository.arriveAtSender(deliveryId);
  @override
  Future<ParcelReturn> sendResend() => repository.resendReturnCode(deliveryId);
  @override
  Future<ParcelReturn> sendCode(String code) =>
      repository.confirmReturn(deliveryId, code);
}

/// DRV-05. The code verifies the recipient, then the driver confirms the handover.
class DropOffController extends StopController<DropOff> {
  DropOffController(super.repository, super.deliveryId);

  @override
  bool get departed =>
      arrived ||
      details?.startedAt != null ||
      mission?.dropOffStartedAt != null;
  @override
  bool get awaitsDeparture => !departed && mission?.dropOffRequestedAt != null;
  bool get verified => details?.verifiedAt != null;
  @override
  bool get done => details?.deliveredAt != null;

  /// A completed mission stays here, to show the handover after a lost answer.
  @override
  bool isWithdrawn(Mission mission) =>
      mission.isRemoved ||
      mission.status == MissionStatus.failed ||
      mission.returnRequiredAt != null;
  @override
  Future<DropOff> read() => repository.dropOff(deliveryId);
  @override
  Future<Mission> sendStart() => repository.startDropOff(deliveryId);
  @override
  Future<DropOff> sendArrival() => repository.arriveAtDropOff(deliveryId);
  @override
  Future<DropOff> sendResend() => repository.resendDropOffCode(deliveryId);
  @override
  Future<DropOff> sendCode(String code) =>
      repository.verifyRecipient(deliveryId, code);

  /// Closes the delivery. It can be sent again after a lost answer.
  Future<void> handOver() =>
      run(StopCommand.handOver, () => repository.confirmDropOff(deliveryId));
}
