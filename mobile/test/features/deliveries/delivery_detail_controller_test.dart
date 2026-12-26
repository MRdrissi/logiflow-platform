import 'dart:async';
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/features/deliveries/data/delivery_api_service.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/presentation/delivery_detail_controller.dart';

import 'v2_fixtures.dart' as v2;

const _detailPath = '/api/deliveries/${v2.id}';
const _historyPath = '$_detailPath/history';
const _otherId = 'a18a512b-7f91-44ac-8f07-c5e29e2db399';

http.Response _ok(Object body) =>
    http.Response.bytes(utf8.encode(jsonEncode(body)), 200);

Map<String, dynamic> _history(List<Object?> events) => {
  'deliveryId': v2.id,
  'events': events,
};

void main() {
  late List<http.Request> calls;
  late List<FutureOr<http.Response> Function()> replies;
  late DeliveryDetailController model;
  late bool disposed;

  setUp(() {
    calls = [];
    replies = [];
    final api = ApiClient(
      client: MockClient((request) async {
        calls.add(request);
        if (replies.isEmpty) return http.Response('', 500);
        return replies.removeAt(0)();
      }),
      accessToken: () => 'test',
      renewAccessToken: () async => null,
    );
    addTearDown(api.close);
    model = DeliveryDetailController(
      DeliveryRepository(DeliveryApiService(api)),
      v2.id,
    );
    disposed = false;
    addTearDown(() {
      if (!disposed) model.dispose();
    });
  });

  void respond(Object body) => replies.add(() => _ok(body));
  void fail(int status) => replies.add(() => http.Response('', status));
  Iterable<String> paths() => calls.map((request) => request.url.path);

  void pending() {
    respond(v2.requested);
    respond(_history([(v2.history['events'] as List).last]));
  }

  test(
    'Reads the detail first then the authenticated business history',
    () async {
      expect(calls, isEmpty);
      expect(model.delivery, isNull);
      expect(model.canCancel, isFalse);
      pending();
      final operation = model.refresh();
      expect(model.loadingDetail, isTrue);
      await operation;
      expect(paths(), [_detailPath, _historyPath]);
      for (final call in calls) {
        expect(call.method, 'GET');
        expect(call.headers['Authorization'], 'Bearer test');
        expect(call.url.hasQuery, isFalse);
      }
      expect(model.delivery!.reference, v2.requested['reference']);
      expect(model.delivery!.price!.centimes, 3500);
      expect(model.events.single.type, 'DeliveryCreated');
      expect(model.canCancel, isTrue);
      expect(model.busy, isFalse);
      expect(model.detailError, isNull);
      expect(model.historyError, isNull);
    },
  );

  test('Cancelled stays readable with immutable newest-first events', () async {
    respond(v2.cancelled);
    respond(_history((v2.history['events'] as List).reversed.toList()));
    await model.refresh();
    expect(model.delivery!.status, DeliveryStatus.cancelled);
    expect(model.canCancel, isFalse);
    expect(model.events.map((e) => e.type), [
      'DeliveryCancelled',
      'DeliveryCreated',
    ]);
    expect(() => model.events.clear(), throwsUnsupportedError);
  });

  test('An empty history and incomplete projections invent no steps', () async {
    respond({'id': v2.id, 'reference': 'LF-OLD', 'status': 'REQUESTED'});
    respond(_history([]));
    await model.refresh();
    expect(model.delivery!.price, isNull);
    expect(model.canCancel, isFalse);
    expect(model.events, isEmpty);
    expect(model.historyError, isNull);
  });

  test(
    'Older events without versions fall back to their occurrence times',
    () async {
      respond(v2.cancelled);
      respond(
        _history([
          {'type': 'DeliveryCreated', 'occurredAt': '2027-01-10T12:00:00Z'},
          {'type': 'DeliveryCancelled', 'occurredAt': '2027-01-10T12:15:00Z'},
        ]),
      );
      await model.refresh();
      expect(model.events.first.type, 'DeliveryCancelled');
      expect(model.events.last.type, 'DeliveryCreated');
    },
  );

  test(
    'Concurrent refresh and retry do not duplicate in-flight reads',
    () async {
      final started = Completer<void>();
      final done = Completer<http.Response>();
      respond(v2.requested);
      replies.add(() {
        started.complete();
        return done.future;
      });
      final loading = model.refresh();
      await started.future;
      expect(model.loadingHistory, isTrue);
      expect(model.delivery!.status, DeliveryStatus.requested);
      expect(model.canCancel, isFalse);
      await model.refresh();
      await model.retry();
      done.complete(_ok(_history([])));
      await loading;
      expect(paths(), [_detailPath, _historyPath]);
      expect(model.busy, isFalse);
    },
  );

  test('A failed detail skips history and retry loads the pair', () async {
    fail(503);
    await model.refresh();
    expect(paths(), [_detailPath]);
    expect(model.detailError, DeliveryFailure.unavailable);
    expect(model.delivery, isNull);
    pending();
    await model.retry();
    expect(paths(), [_detailPath, _detailPath, _historyPath]);
    expect(model.detailError, isNull);
    expect(model.canCancel, isTrue);
  });

  test('A history network failure retries history only', () async {
    respond(v2.cancelled);
    replies.add(() => throw http.ClientException('Offline'));
    await model.refresh();
    expect(model.delivery!.status, DeliveryStatus.cancelled);
    expect(model.historyError, DeliveryFailure.network);
    expect(model.detailError, isNull);
    respond(v2.history);
    await model.retry();
    expect(paths(), [_detailPath, _historyPath, _historyPath]);
    expect(model.events, hasLength(2));
    expect(model.historyError, isNull);
  });

  for (final entry in const {
    401: DeliveryFailure.unauthorized,
    403: DeliveryFailure.forbidden,
    404: DeliveryFailure.notFound,
  }.entries) {
    test('Detail ${entry.key} clears cached data and skips history', () async {
      pending();
      await model.refresh();
      fail(entry.key);
      await model.refresh();
      expect(paths(), [_detailPath, _historyPath, _detailPath]);
      expect(model.detailError, entry.value);
      expect(model.delivery, isNull);
      expect(model.events, isEmpty);
      expect(model.canCancel, isFalse);
    });

    test('History ${entry.key} hides the entire resource', () async {
      respond(v2.requested);
      fail(entry.key);
      await model.refresh();
      expect(model.detailError, entry.value);
      expect(model.historyError, isNull);
      expect(model.delivery, isNull);
      expect(model.events, isEmpty);
      expect(model.canCancel, isFalse);
    });
  }

  test('Wrong resource IDs are rejected by the real repository', () async {
    respond({...v2.requested, 'id': _otherId});
    await model.refresh();
    expect(model.detailError, DeliveryFailure.invalidResponse);
    expect(paths(), [_detailPath]);
    respond(v2.requested);
    respond({...v2.history, 'deliveryId': _otherId});
    await model.retry();
    expect(model.historyError, DeliveryFailure.invalidResponse);
    expect(model.events, isEmpty);
    expect(model.canCancel, isFalse);
  });

  test(
    'A concurrent cancellation reconciles the detail exactly once',
    () async {
      respond(v2.requested);
      respond(v2.history);
      respond(v2.cancelled);
      await model.refresh();
      expect(paths(), [_detailPath, _historyPath, _detailPath]);
      expect(model.delivery!.status, DeliveryStatus.cancelled);
      expect(model.canCancel, isFalse);
      expect(model.events.first.version, 2);
      expect(model.historyError, isNull);
    },
  );

  test(
    'Persistent version mismatch blocks stale actions without looping',
    () async {
      respond(v2.requested);
      respond(v2.history);
      respond(v2.requested);
      await model.refresh();
      expect(calls, hasLength(3));
      expect(model.events, isEmpty);
      expect(model.canCancel, isFalse);
      expect(model.historyError, DeliveryFailure.invalidResponse);
      respond(v2.cancelled);
      respond(v2.history);
      await model.retry();
      expect(model.historyError, isNull);
      expect(model.events, hasLength(2));
      expect(calls, hasLength(5));
    },
  );

  test(
    'A failed refresh preserves cached rows but disables cancellation',
    () async {
      pending();
      await model.refresh();
      fail(503);
      await model.refresh();
      expect(model.delivery!.id, v2.id);
      expect(model.events.single.type, 'DeliveryCreated');
      expect(model.detailError, DeliveryFailure.unavailable);
      expect(model.canCancel, isFalse);
    },
  );

  test('Duplicate aggregate versions are not rendered twice', () async {
    final event = (v2.history['events'] as List).last;
    respond(v2.requested);
    respond(_history([event, event]));
    await model.refresh();
    expect(model.historyError, DeliveryFailure.invalidResponse);
    expect(model.events, isEmpty);
  });

  test(
    'Disposal before the detail returns prevents the history request',
    () async {
      final gate = Completer<http.Response>();
      replies.add(() => gate.future);
      final loading = model.refresh();
      model.dispose();
      disposed = true;
      gate.complete(_ok(v2.requested));
      await loading;
      expect(paths(), [_detailPath]);
      expect(model.delivery, isNull);
    },
  );
}
