import '../../../core/network/api_client.dart';
import '../domain/delivery.dart';
import '../domain/delivery_draft.dart';
import '../domain/delivery_requests.dart';

class DeliveryApiService {
  static const _base = '/api/deliveries';
  final ApiClient _client;

  const DeliveryApiService(this._client);

  Future<Json> quote(DeliveryDraft draft) =>
      _client.postJson('$_base/quote', draft.toJson());

  Future<Json> create(DeliveryQuote quote) => _client.postJson(
    _base,
    quote.confirmationJson(),
    idempotencyKey: quote.commandKey,
    expectedStatus: 201,
  );

  Future<Json> list(DeliveryQuery query) =>
      _client.getJson(_base, query: query.toQuery());

  Future<Json> detail(String id) => _client.getJson('$_base/${requireId(id)}');

  Future<Json> history(String id) =>
      _client.getJson('$_base/${requireId(id)}/history');

  Future<Json> cancel(CancelDelivery command) => _client.postJson(
    '$_base/${command.deliveryId}/cancel',
    command.toJson(),
    idempotencyKey: command.commandKey,
  );
}
