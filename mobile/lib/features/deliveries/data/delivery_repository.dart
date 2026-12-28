import '../../../core/network/api_client.dart';
import '../domain/delivery.dart';
import '../domain/delivery_draft.dart';
import '../domain/delivery_requests.dart';
import 'delivery_api_service.dart';

enum DeliveryFailure {
  network,
  unauthorized,
  forbidden,
  notFound,
  validation,
  notFeasible,
  addressNotResolved,
  requote,
  versionConflict,
  idempotencyConflict,
  unavailable,
  invalidResponse,
}

class DeliveryException implements Exception {
  final DeliveryFailure failure;
  final String? code;
  final int? statusCode;

  const DeliveryException(this.failure, {this.code, this.statusCode});

  factory DeliveryException.fromApi(ApiException error) {
    final failure = switch (error.failure) {
      ApiFailure.network => DeliveryFailure.network,
      ApiFailure.unauthorized => DeliveryFailure.unauthorized,
      ApiFailure.forbidden => DeliveryFailure.forbidden,
      ApiFailure.unavailable => switch ((error.statusCode, error.code)) {
        (400, _) => DeliveryFailure.validation,
        (404, _) => DeliveryFailure.notFound,
        (409, 'QUOTE_INVALID' || 'QUOTE_MISMATCH') => DeliveryFailure.requote,
        (409, 'INVALID_DELIVERY_STATE' || 'VERSION_CONFLICT') =>
          DeliveryFailure.versionConflict,
        (409, 'IDEMPOTENCY_CONFLICT') => DeliveryFailure.idempotencyConflict,
        (422, 'ADDRESS_NOT_RESOLVED') => DeliveryFailure.addressNotResolved,
        (422, 'DELIVERY_NOT_FEASIBLE') => DeliveryFailure.notFeasible,
        (int status, _) when status >= 200 && status < 300 =>
          DeliveryFailure.invalidResponse,
        _ => DeliveryFailure.unavailable,
      },
    };
    return DeliveryException(
      failure,
      code: error.code,
      statusCode: error.statusCode,
    );
  }
}

/// The caller retains the quote or cancellation for an unchanged retry.
/// Only ApiClient may replay a request automatically, after token renewal.
class DeliveryRepository {
  final DeliveryApiService _api;
  const DeliveryRepository(this._api);

  Future<DeliveryQuote> quote(DeliveryDraft draft) => _read(
    () => _api.quote(draft),
    (json) => DeliveryQuote.fromJson(draft, json),
  );

  Future<Delivery> create(DeliveryQuote quote) => _read(
    () => _api.create(quote),
    (json) => _confirmed(json, DeliveryStatus.requested),
  );

  Future<DeliveryPage> list([DeliveryQuery query = const DeliveryQuery()]) =>
      _read(() => _api.list(query), DeliveryPage.fromJson);

  Future<Delivery> detail(String id) => _read(() => _api.detail(id), (json) {
    final result = Delivery.fromJson(json);
    if (result.id != id) throw const FormatException('Unexpected delivery');
    return result;
  });

  Future<DeliveryHistory> history(String id) =>
      _read(() => _api.history(id), (json) {
        final result = DeliveryHistory.fromJson(json);
        if (result.deliveryId != id) {
          throw const FormatException('Unexpected history');
        }
        return result;
      });

  Future<Delivery> cancel(CancelDelivery command) =>
      _read(() => _api.cancel(command), (json) {
        final result = _confirmed(json, DeliveryStatus.cancelled);
        if (result.id != command.deliveryId ||
            result.version != command.expectedVersion + 1) {
          throw const FormatException('Unexpected cancellation');
        }
        return result;
      });

  Delivery _confirmed(Json json, DeliveryStatus expected) {
    final result = Delivery.fromJson(json);
    if (result.status != expected ||
        (result.version ?? 0) < 1 ||
        (expected == DeliveryStatus.requested && result.version != 1) ||
        result.parcel == null ||
        result.pickup == null ||
        result.destination == null ||
        result.price == null ||
        result.reference.trim().isEmpty ||
        (expected == DeliveryStatus.cancelled && result.cancellation == null)) {
      throw const FormatException('Incomplete command response');
    }
    return result;
  }

  Future<T> _read<T>(
    Future<Json> Function() request,
    T Function(Json) decode,
  ) async {
    final Json body;
    try {
      body = await request();
    } on ArgumentError {
      throw const DeliveryException(DeliveryFailure.validation);
    } on FormatException {
      throw const DeliveryException(DeliveryFailure.validation);
    } on ApiException catch (error) {
      throw DeliveryException.fromApi(error);
    }

    // Normalize schema errors only while decoding the remote response.
    try {
      return decode(body);
    } on FormatException {
      throw const DeliveryException(DeliveryFailure.invalidResponse);
    } on TypeError {
      throw const DeliveryException(DeliveryFailure.invalidResponse);
    } on ArgumentError {
      throw const DeliveryException(DeliveryFailure.invalidResponse);
    }
  }
}
