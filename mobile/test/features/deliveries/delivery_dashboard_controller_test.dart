import 'dart:async';
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/features/deliveries/data/delivery_api_service.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';
import 'package:mobile/features/deliveries/presentation/delivery_dashboard_controller.dart';

import 'v2_fixtures.dart' as v2;

class _Repository extends Fake implements DeliveryRepository {
  final calls = <DeliveryQuery>[];
  final replies = <Completer<DeliveryPage>>[];

  @override
  Future<DeliveryPage> list([DeliveryQuery query = const DeliveryQuery()]) {
    calls.add(query);
    final reply = Completer<DeliveryPage>();
    replies.add(reply);
    return reply.future;
  }

  void answer(
    int call,
    List<int> ids, {
    int? total,
    int page = 0,
    bool? cancelled,
    Map<String, dynamic>? delivery,
  }) {
    final query = calls[call];
    final history = cancelled ?? (query.tab == DeliveryTab.history);
    final count = total ?? ids.length;
    replies[call].complete(
      DeliveryPage.fromJson({
        'content': [
          for (final id in ids)
            {
              ...(delivery ?? (history ? v2.cancelled : v2.requested)),
              'id': 'a18a512b-7f91-44ac-8f07-${id.toString().padLeft(12, '0')}',
              'reference': 'LF-$id',
            },
        ],
        'page': page,
        'size': query.size,
        'totalElements': count,
        'totalPages': (count + query.size - 1) ~/ query.size,
      }),
    );
  }

  void fail(int call, DeliveryFailure failure) =>
      replies[call].completeError(DeliveryException(failure));
}

void main() {
  late _Repository repo;
  late DeliveryDashboardController model;

  setUp(() {
    repo = _Repository();
    model = DeliveryDashboardController(repo);
    addTearDown(model.dispose);
  });

  Future<void> seed() async {
    final pending = model.refresh();
    repo.answer(0, [8, 5], total: 12);
    repo.answer(1, [3], total: 4);
    await pending;
  }

  test('Scheduled deliveries stay active and cancellable', () async {
    final pending = model.refresh();
    repo.replies.first.complete(
      DeliveryPage.fromJson({
        'content': [
          {...v2.requested, 'status': 'SCHEDULED', 'version': 2},
        ],
        'page': 0,
        'size': 2,
        'totalElements': 1,
        'totalPages': 1,
      }),
    );
    repo.answer(1, []);
    await pending;
    final item = model.active.items.single;
    expect(item.status, DeliveryStatus.scheduled);
    expect(item.canCancel, isTrue);
  });

  test('Idle, loading and empty are distinct for each section', () async {
    expect(repo.calls, isEmpty);
    expect(model.loading, isFalse);
    expect(model.active.isEmpty, isFalse);
    final pending = model.refresh();
    expect(model.active.loading, isTrue);
    expect(model.history.loading, isTrue);
    repo.answer(1, []);
    await Future<void>.delayed(Duration.zero);
    expect(model.history.isEmpty, isTrue);
    expect(model.active.loading, isTrue);
    repo.answer(0, []);
    await pending;
    expect(model.active.isEmpty, isTrue);
    expect(model.loading, isFalse);
  });

  test('Keeps server order and never fetches additional pages', () async {
    await seed();
    expect(repo.calls, hasLength(2));
    expect(model.active.items.map((d) => d.reference), ['LF-8', 'LF-5']);
    expect(model.history.items.single.reference, 'LF-3');
    expect(model.history.items.single.status, DeliveryStatus.cancelled);
    expect(() => model.active.items.clear(), throwsUnsupportedError);
  });

  test('A partial failure retries only the failed section', () async {
    final pending = model.refresh();
    repo.answer(0, [8]);
    repo.fail(1, DeliveryFailure.network);
    await pending;
    expect(model.history.isEmpty, isFalse);
    expect(model.history.failure, DeliveryFailure.network);
    expect(model.active.items.single.reference, 'LF-8');
    final retry = model.retryFailed();
    await model.retryFailed();
    expect(repo.calls, hasLength(3));
    expect(repo.calls.last.tab, DeliveryTab.history);
    repo.answer(2, [1]);
    await retry;
    expect(model.history.failure, isNull);
    expect(model.history.items.single.reference, 'LF-1');
    await model.retryFailed();
    expect(repo.calls, hasLength(3));
  });

  test('A temporary failure keeps previously loaded rows', () async {
    await seed();
    final pending = model.refresh();
    expect(model.active.items, hasLength(2));
    repo.fail(2, DeliveryFailure.unavailable);
    repo.answer(3, []);
    await pending;
    expect(model.active.items, hasLength(2));
    expect(model.active.failure, DeliveryFailure.unavailable);
    expect(model.history.isEmpty, isTrue);
  });

  test(
    'A refresh after creation supersedes older results and errors',
    () async {
      final older = model.refresh();
      final newer = model.refresh();
      repo.answer(2, [9]);
      repo.answer(3, [7]);
      await newer;
      repo.answer(0, [1]);
      repo.fail(1, DeliveryFailure.network);
      await older;
      expect(model.active.items.single.reference, 'LF-9');
      expect(model.history.items.single.reference, 'LF-7');
      expect(model.history.failure, isNull);
    },
  );

  for (final failure in [
    DeliveryFailure.unauthorized,
    DeliveryFailure.forbidden,
  ]) {
    test('$failure clears both sections and rejects late data', () async {
      await seed();
      final pending = model.refresh();
      repo.fail(3, failure);
      await Future<void>.delayed(Duration.zero);
      expect(model.active.items, isEmpty);
      expect(model.history.items, isEmpty);
      repo.answer(2, [10]);
      await pending;
      expect(model.active.items, isEmpty);
      expect(model.active.failure, failure);
      expect(model.history.failure, failure);
      expect(model.loading, isFalse);
    });
  }

  for (final (active, closed) in [
    (v2.pickingUp, v2.delivered),
    (v2.inTransit, v2.failed),
  ]) {
    test(
      '${active['status']} is active, ${closed['status']} is past',
      () async {
        var pending = model.refresh();
        repo.answer(0, [1], delivery: active);
        repo.answer(1, [2], delivery: closed);
        await pending;
        expect(model.active.items.single.reference, 'LF-1');
        expect(model.history.items.single.reference, 'LF-2');

        pending = model.refresh();
        repo.answer(2, [1], delivery: closed);
        repo.answer(3, [2], delivery: active);
        await pending;
        expect(model.active.failure, DeliveryFailure.invalidResponse);
        expect(model.history.failure, DeliveryFailure.invalidResponse);
      },
    );
  }

  test('Rejects duplicates and rows in the wrong section', () async {
    final pending = model.refresh();
    repo.answer(0, [1, 1]);
    repo.answer(1, [2], cancelled: false);
    await pending;
    expect(model.active.failure, DeliveryFailure.invalidResponse);
    expect(model.history.failure, DeliveryFailure.invalidResponse);
  });

  test('Rejects inconsistent totals and unexpected page numbers', () async {
    final pending = model.refresh();
    repo.answer(0, [1], total: 4);
    repo.answer(1, [2], page: 1);
    await pending;
    expect(model.active.failure, DeliveryFailure.invalidResponse);
    expect(model.history.failure, DeliveryFailure.invalidResponse);
  });

  test(
    'A cancellation between the two reads cannot duplicate a card',
    () async {
      final pending = model.refresh();
      repo.answer(1, [4]);
      repo.answer(0, [4, 3]);
      await pending;
      expect(model.active.items.single.reference, 'LF-3');
      expect(model.history.items.single.reference, 'LF-4');
    },
  );

  test(
    'Disposal ignores pending requests and prevents further reads',
    () async {
      final other = DeliveryDashboardController(repo);
      var notifications = 0;
      other.addListener(() => notifications++);
      final pending = other.refresh();
      other.dispose();
      repo.answer(0, [1]);
      repo.fail(1, DeliveryFailure.network);
      await pending;
      await other.refresh();
      expect(other.active.items, isEmpty);
      expect(notifications, 1);
      expect(repo.calls, hasLength(2));
    },
  );

  test('The real repository sends exactly two authenticated GETs', () async {
    final calls = <http.Request>[];
    final api = ApiClient(
      client: MockClient((request) async {
        calls.add(request);
        final size = int.parse(request.url.queryParameters['size']!);
        return http.Response(jsonEncode({...v2.emptyPage, 'size': size}), 200);
      }),
      accessToken: () => 'test',
      renewAccessToken: () async => null,
    );
    addTearDown(api.close);
    final dashboard = DeliveryDashboardController(
      DeliveryRepository(DeliveryApiService(api)),
    );
    addTearDown(dashboard.dispose);
    await dashboard.refresh();
    expect(calls, hasLength(2));
    for (final request in calls) {
      expect(request.method, 'GET');
      expect(request.url.path, '/api/deliveries');
      expect(request.headers['Authorization'], 'Bearer test');
    }
    expect(
      calls.map((r) => r.url.queryParameters),
      unorderedEquals([
        {'page': '0', 'size': '2', 'tab': 'ACTIVE', 'sort': 'createdAt,desc'},
        {'page': '0', 'size': '1', 'tab': 'HISTORY', 'sort': 'createdAt,desc'},
      ]),
    );
    expect(dashboard.active.isEmpty, isTrue);
    expect(dashboard.history.isEmpty, isTrue);
  });
}
