import '../../../core/network/api_client.dart';
import '../../deliveries/domain/delivery.dart';
import '../../deliveries/domain/delivery_draft.dart';
import '../domain/driver_history.dart';
import '../domain/incident.dart';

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

  Future<Json> startPickup(String deliveryId) => _client.postEmpty(
    '$_base/missions/${requireId(deliveryId)}/start-pickup',
  );

  Future<Json> pickup(String deliveryId) =>
      _client.getJson(_pickup(deliveryId));

  Future<Json> arriveAtPickup(String deliveryId) =>
      _client.postEmpty('${_pickup(deliveryId)}/arrival');

  Future<Json> resendPickupCode(String deliveryId) =>
      _client.postEmpty('${_pickup(deliveryId)}/code');

  Future<Json> confirmPickup(String deliveryId, String code) =>
      _client.postJson('${_pickup(deliveryId)}/confirmation', {'code': code});

  Future<Json> startDropOff(String deliveryId) => _client.postEmpty(
    '$_base/missions/${requireId(deliveryId)}/start-drop-off',
  );

  Future<Json> dropOff(String deliveryId) =>
      _client.getJson(_dropOff(deliveryId));

  Future<Json> arriveAtDropOff(String deliveryId) =>
      _client.postEmpty('${_dropOff(deliveryId)}/arrival');

  Future<Json> resendDropOffCode(String deliveryId) =>
      _client.postEmpty('${_dropOff(deliveryId)}/code');

  Future<Json> verifyRecipient(String deliveryId, String code) =>
      _client.postJson('${_dropOff(deliveryId)}/verification', {'code': code});

  Future<Json> confirmDropOff(String deliveryId) =>
      _client.postEmpty('${_dropOff(deliveryId)}/confirmation');

  Future<Json> startReturn(String deliveryId) => _client.postEmpty(
    '$_base/missions/${requireId(deliveryId)}/start-return',
  );

  Future<Json> parcelReturn(String deliveryId) =>
      _client.getJson(_return(deliveryId));

  Future<Json> arriveAtSender(String deliveryId) =>
      _client.postEmpty('${_return(deliveryId)}/arrival');

  Future<Json> resendReturnCode(String deliveryId) =>
      _client.postEmpty('${_return(deliveryId)}/code');

  Future<Json> confirmReturn(String deliveryId, String code) =>
      _client.postJson('${_return(deliveryId)}/confirmation', {'code': code});

  Future<Json> reportIncident(IncidentReport report) => _client.postJson(
    '$_base/incidents',
    report.toJson(),
    idempotencyKey: report.commandKey,
    expectedStatus: 201,
  );

  Future<Json> incident(String id) =>
      _client.getJson('$_base/incidents/${requireId(id)}');

  Future<Json> incidents({required int size, String? deliveryId}) =>
      _client.getJson(
        '$_base/incidents',
        query: {
          'size': '$size',
          if (deliveryId != null) 'deliveryId': requireId(deliveryId),
        },
      );

  Future<List<dynamic>> transfers() => _client.getJsonList('$_base/transfers');

  Future<Json> confirmHandover(String deliveryId) => _client.postEmpty(
    '$_base/transfers/${requireId(deliveryId)}/confirm-handover',
  );

  Future<Json> confirmReceipt(String deliveryId) => _client.postEmpty(
    '$_base/transfers/${requireId(deliveryId)}/confirm-receipt',
  );

  Future<Json> history(
    HistoryFilter filter, {
    required int page,
    required int size,
  }) {
    final month = filter.month;
    return _client.getJson(
      '$_base/history',
      query: {
        'page': '$page',
        'size': '$size',
        if (filter.search.isNotEmpty) 'search': filter.search,
        if (month != null) ...{
          'from': _day(month),
          'to': _day(DateTime(month.year, month.month + 1, 0)),
        },
        if (filter.outcome case final outcome?)
          'outcome': outcome.name.toUpperCase(),
      },
    );
  }

  Future<Json> historyDetails(String deliveryId) =>
      _client.getJson('$_base/history/${requireId(deliveryId)}');

  Future<Json> deliverySteps(String deliveryId) => _client.getJson(
    '/api/deliveries/${requireId(deliveryId)}/driver-history',
  );

  static String _day(DateTime day) => [
    day.year.toString().padLeft(4, '0'),
    day.month.toString().padLeft(2, '0'),
    day.day.toString().padLeft(2, '0'),
  ].join('-');

  static String _pickup(String deliveryId) =>
      '/api/deliveries/${requireId(deliveryId)}/pickup';

  static String _dropOff(String deliveryId) =>
      '/api/deliveries/${requireId(deliveryId)}/drop-off';

  static String _return(String deliveryId) =>
      '/api/deliveries/${requireId(deliveryId)}/return';

  Future<Json> currentRoute() => _client.getJson('$_base/route');

  Future<Json> route(String reference) {
    if (!RegExp(r'^[A-Za-z0-9-]{1,20}$').hasMatch(reference)) {
      throw const FormatException('Invalid route reference');
    }
    return _client.getJson('$_base/routes/$reference');
  }
}
