import '../../../core/network/api_client.dart';
import '../../deliveries/domain/delivery.dart';
import '../../deliveries/domain/delivery_draft.dart';

/// The token alone identifies the driver: no request names one.
class DriverApiService {
  static const _base = '/api/drivers/me';
  final ApiClient _client;

  const DriverApiService(this._client);

  Future<Json> profile() => _client.getJson(_base);

  Future<Json> startShift() => _client.postEmpty('$_base/shift/start');

  Future<Json> endShift() => _client.postEmpty('$_base/shift/end');

  Future<List<dynamic>> missions() => _client.getJsonList('$_base/missions');

  Future<Json> mission(String deliveryId) =>
      _client.getJson('$_base/missions/${requireId(deliveryId)}');

  Future<Json> acknowledge(String deliveryId) =>
      _client.postEmpty('$_base/missions/${requireId(deliveryId)}/acknowledge');

  Future<Json> currentRoute() => _client.getJson('$_base/route');

  Future<Json> route(String reference) {
    if (!RegExp(r'^[A-Za-z0-9-]{1,20}$').hasMatch(reference)) {
      throw const FormatException('Invalid route reference');
    }
    return _client.getJson('$_base/routes/$reference');
  }
}
