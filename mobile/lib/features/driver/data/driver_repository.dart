import '../../../core/network/api_client.dart';
import '../domain/driver.dart';
import '../domain/driver_route.dart';
import '../domain/mission.dart';
import '../domain/stop_details.dart';
import 'driver_api_service.dart';

enum DriverFailure {
  network,
  unauthorized,
  forbidden,

  /// The account has the DRIVER role but no driver profile.
  profileNotFound,
  missionNotFound,
  routeNotFound,

  /// Cancelled or reassigned: reload the mission to show why.
  missionRemoved,

  /// The shift cannot end during a route.
  driverBusy,

  /// The shift cannot start.
  accountSuspended,

  /// The shift cannot start again: the vehicle broke down with parcels on board.
  parcelsAwaitingTransfer,

  /// The departure is refused.
  missionNotAcknowledged,
  stopNotNext,
  routeNotStarted,
  nextAttemptTooEarly,
  driverOffline,

  /// The delivery has not resumed yet after a transfer between two drivers.
  deliveryInterrupted,

  /// The displayed step is out of date: read it again.
  stepChanged,
  codeInvalid,
  codeExpired,
  codeBlocked,
  codeResendTooSoon,
  codeResendLimitReached,
  validation,
  unavailable,
  invalidResponse;

  /// Another attempt can succeed without any other action.
  bool get isTemporary => this == network || this == unavailable;
}

class DriverException implements Exception {
  final DriverFailure failure;
  final String? code;
  final int? statusCode;

  const DriverException(this.failure, {this.code, this.statusCode});

  factory DriverException.fromApi(ApiException error) {
    final failure = switch (error.failure) {
      ApiFailure.network => DriverFailure.network,
      ApiFailure.unauthorized => DriverFailure.unauthorized,
      ApiFailure.forbidden => DriverFailure.forbidden,
      ApiFailure.unavailable => switch ((error.statusCode, error.code)) {
        (400, _) => DriverFailure.validation,
        (404, 'DRIVER_NOT_FOUND') => DriverFailure.profileNotFound,
        (404, 'MISSION_NOT_FOUND') ||
        (404, 'DELIVERY_NOT_FOUND') => DriverFailure.missionNotFound,
        (404, 'ROUTE_NOT_FOUND') => DriverFailure.routeNotFound,
        (409, 'MISSION_REMOVED') => DriverFailure.missionRemoved,
        (409, 'DRIVER_BUSY') => DriverFailure.driverBusy,
        (409, 'ACCOUNT_SUSPENDED') => DriverFailure.accountSuspended,
        (409, 'PARCELS_AWAITING_TRANSFER') =>
          DriverFailure.parcelsAwaitingTransfer,
        (409, 'MISSION_NOT_ACKNOWLEDGED') =>
          DriverFailure.missionNotAcknowledged,
        (409, 'STOP_NOT_NEXT') => DriverFailure.stopNotNext,
        (409, 'ROUTE_NOT_STARTED') => DriverFailure.routeNotStarted,
        (409, 'NEXT_ATTEMPT_TOO_EARLY') => DriverFailure.nextAttemptTooEarly,
        (409, 'DRIVER_OFFLINE') => DriverFailure.driverOffline,
        (409, 'DELIVERY_INTERRUPTED') => DriverFailure.deliveryInterrupted,
        (409, 'INVALID_DELIVERY_STATE') ||
        (409, 'VERSION_CONFLICT') ||
        (409, 'CODE_ALREADY_USED') => DriverFailure.stepChanged,
        (409, 'CODE_INVALID') => DriverFailure.codeInvalid,
        (409, 'CODE_EXPIRED') => DriverFailure.codeExpired,
        (409, 'CODE_BLOCKED') => DriverFailure.codeBlocked,
        (409, 'CODE_RESEND_TOO_SOON') => DriverFailure.codeResendTooSoon,
        (409, 'CODE_RESEND_LIMIT_REACHED') =>
          DriverFailure.codeResendLimitReached,
        (int status, _) when status >= 200 && status < 300 =>
          DriverFailure.invalidResponse,
        _ => DriverFailure.unavailable,
      },
    };
    return DriverException(
      failure,
      code: error.code,
      statusCode: error.statusCode,
    );
  }

  @override
  String toString() => 'DriverException: ${failure.name}';
}

/// The server decides every change. Apart from the resend of a code, a command
/// can be repeated safely after a network failure: a second one changes nothing.
class DriverRepository {
  final DriverApiService _api;
  const DriverRepository(this._api);

  Future<Driver> profile() => _read(_api.profile, Driver.fromJson);

  Future<Driver> startShift() => _read(
    _api.startShift,
    (json) => _expect(Driver.fromJson(json), (driver) => driver.onShift),
  );

  Future<Driver> endShift() => _read(
    _api.endShift,
    (json) => _expect(Driver.fromJson(json), (driver) => !driver.onShift),
  );

  /// Current missions, and those removed until the end of their route day.
  Future<List<Mission>> missions() => _read(
    _api.missions,
    (json) => List.unmodifiable(
      json.cast<Map<String, dynamic>>().map(Mission.fromJson),
    ),
  );

  Future<Mission> mission(String deliveryId) => _read(
    () => _api.mission(deliveryId),
    (json) => _expect(
      Mission.fromJson(json),
      (mission) => mission.deliveryId == deliveryId,
    ),
  );

  Future<Mission> acknowledge(String deliveryId) => _read(
    () => _api.acknowledge(deliveryId),
    (json) => _expect(
      Mission.fromJson(json),
      (mission) =>
          mission.deliveryId == deliveryId &&
          mission.status == MissionStatus.acknowledged,
    ),
  );

  /// The answer only records the request: read the mission until the system
  /// accepts the departure or removes the mission.
  Future<Mission> startPickup(String deliveryId) => _read(
    () => _api.startPickup(deliveryId),
    (json) => _expect(
      Mission.fromJson(json),
      (mission) => mission.deliveryId == deliveryId,
    ),
  );

  Future<Pickup> pickup(String deliveryId) => _details(
    deliveryId,
    () => _api.pickup(deliveryId),
    Pickup.fromJson,
    (_) => true,
  );

  /// Also sends the code to the sender.
  Future<Pickup> arriveAtPickup(String deliveryId) => _details(
    deliveryId,
    () => _api.arriveAtPickup(deliveryId),
    Pickup.fromJson,
    (pickup) => pickup.arrivedAt != null,
  );

  Future<Pickup> resendPickupCode(String deliveryId) => _details(
    deliveryId,
    () => _api.resendPickupCode(deliveryId),
    Pickup.fromJson,
    (pickup) => pickup.code != null,
  );

  Future<Pickup> confirmPickup(String deliveryId, String code) => _details(
    deliveryId,
    () => _api.confirmPickup(deliveryId, code),
    Pickup.fromJson,
    (pickup) => pickup.collectedAt != null,
  );

  /// As for a pickup, the answer only records the request.
  Future<Mission> startDropOff(String deliveryId) => _read(
    () => _api.startDropOff(deliveryId),
    (json) => _expect(
      Mission.fromJson(json),
      (mission) => mission.deliveryId == deliveryId,
    ),
  );

  Future<DropOff> dropOff(String deliveryId) => _details(
    deliveryId,
    () => _api.dropOff(deliveryId),
    DropOff.fromJson,
    (_) => true,
  );

  /// Also sends the code to the recipient.
  Future<DropOff> arriveAtDropOff(String deliveryId) => _details(
    deliveryId,
    () => _api.arriveAtDropOff(deliveryId),
    DropOff.fromJson,
    (dropOff) => dropOff.arrivedAt != null,
  );

  Future<DropOff> resendDropOffCode(String deliveryId) => _details(
    deliveryId,
    () => _api.resendDropOffCode(deliveryId),
    DropOff.fromJson,
    (dropOff) => dropOff.code != null,
  );

  /// The delivery stays in transit until the handover is confirmed.
  Future<DropOff> verifyRecipient(String deliveryId, String code) => _details(
    deliveryId,
    () => _api.verifyRecipient(deliveryId, code),
    DropOff.fromJson,
    (dropOff) => dropOff.verifiedAt != null,
  );

  /// The recipient has the parcel: closes the delivery.
  Future<DropOff> confirmDropOff(String deliveryId) => _details(
    deliveryId,
    () => _api.confirmDropOff(deliveryId),
    DropOff.fromJson,
    (dropOff) => dropOff.deliveredAt != null,
  );

  Future<D> _details<D extends StopDetails>(
    String deliveryId,
    Future<Map<String, dynamic>> Function() request,
    D Function(Map<String, dynamic>) decode,
    bool Function(D) check,
  ) => _read(
    request,
    (json) => _expect(
      decode(json),
      (details) => details.deliveryId == deliveryId && check(details),
    ),
  );

  /// The current route, otherwise the next one. Null when none is planned.
  Future<DriverRoute?> currentRoute() async {
    try {
      return await _read(_api.currentRoute, DriverRoute.fromJson);
    } on DriverException catch (error) {
      if (error.failure == DriverFailure.routeNotFound) return null;
      rethrow;
    }
  }

  Future<DriverRoute> route(String reference) => _read(
    () => _api.route(reference),
    (json) => _expect(
      DriverRoute.fromJson(json),
      (route) => route.reference == reference,
    ),
  );

  T _expect<T>(T value, bool Function(T) check) {
    if (!check(value)) throw const FormatException('Unexpected response');
    return value;
  }

  Future<T> _read<B, T>(
    Future<B> Function() request,
    T Function(B) decode,
  ) async {
    final B body;
    try {
      body = await request();
    } on FormatException {
      throw const DriverException(DriverFailure.validation);
    } on ApiException catch (error) {
      throw DriverException.fromApi(error);
    }

    // Normalize schema errors only while decoding the remote response.
    try {
      return decode(body);
    } on FormatException {
      throw const DriverException(DriverFailure.invalidResponse);
    } on TypeError {
      throw const DriverException(DriverFailure.invalidResponse);
    } on ArgumentError {
      throw const DriverException(DriverFailure.invalidResponse);
    }
  }
}
