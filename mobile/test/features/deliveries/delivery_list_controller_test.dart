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
import 'package:mobile/features/deliveries/presentation/delivery_list_controller.dart';
import 'package:mobile/features/deliveries/presentation/delivery_list_filters.dart';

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

  void answer(List<int> ids, {int? total, int? page, int? call}) {
    final index = call ?? calls.length - 1;
    final query = calls[index];
    final count = total ?? ids.length;
    replies[index].complete(
      DeliveryPage.fromJson({
        'content': [
          for (final id in ids)
            {
              'id': 'a18a512b-7f91-44ac-8f07-${id.toString().padLeft(12, '0')}',
              'reference': 'LF-$id',
              'status': 'REQUESTED',
            },
        ],
        'page': page ?? query.page,
        'size': query.size,
        'totalElements': count,
        'totalPages': (count + query.size - 1) ~/ query.size,
      }),
    );
  }

  void fail(DeliveryFailure failure, {int? call}) =>
      replies[call ?? calls.length - 1].completeError(
        DeliveryException(failure),
      );
}

void main() {
  late _Repository repo;
  late DeliveryListController model;
  late DateTime now;

  setUp(() {
    repo = _Repository();
    now = DateTime(2026, 12, 24, 23, 59);
    model = DeliveryListController(repo, pageSize: 2, clock: () => now);
    addTearDown(model.dispose);
  });

  Iterable<String> references() => model.items.map((item) => item.reference);

  Future<void> firstPage() async {
    final request = model.refresh();
    repo.answer([3, 2], total: 3);
    await request;
  }

  test('Idle, first load and empty results are distinct states', () async {
    expect(repo.calls, isEmpty);
    expect(model.phase, DeliveryListPhase.idle);
    expect(model.isEmpty, isFalse);
    final request = model.refresh();
    expect(model.phase, DeliveryListPhase.loading);
    expect(model.isEmpty, isFalse);
    expect(repo.calls.single.page, 0);
    repo.answer([]);
    await request;
    expect(model.isEmpty, isTrue);
    expect(model.error, isNull);
    expect(model.canLoadMore, isFalse);
  });

  test(
    'Loads once per page, preserves server order and stops at the end',
    () async {
      await firstPage();
      expect(model.totalElements, 3);
      expect(model.canLoadMore, isTrue);
      final next = model.loadMore();
      expect(model.phase, DeliveryListPhase.loadingMore);
      await model.loadMore();
      expect(references(), ['LF-3', 'LF-2']);
      repo.answer([1], total: 3);
      await next;
      await model.loadMore();
      expect(repo.calls.map((q) => q.page), [0, 1]);
      expect(references(), ['LF-3', 'LF-2', 'LF-1']);
      expect(model.items.clear, throwsUnsupportedError);
      expect(model.canLoadMore, isFalse);
    },
  );

  test(
    'Refresh keeps visible rows and replaces the whole list on success',
    () async {
      await firstPage();
      final request = model.refresh();
      expect(model.phase, DeliveryListPhase.refreshing);
      expect(references(), ['LF-3', 'LF-2']);
      await model.loadMore();
      repo.answer([4]);
      await request;
      expect(repo.calls.map((q) => q.page), [0, 0]);
      expect(references(), ['LF-4']);
      expect(model.totalElements, 1);
    },
  );

  test('First-page failure is not empty and retry recovers', () async {
    final request = model.refresh();
    repo.fail(DeliveryFailure.network);
    await request;
    expect(model.phase, DeliveryListPhase.failed);
    expect(model.isEmpty, isFalse);
    expect(model.error?.failure, DeliveryFailure.network);
    final retry = model.retry();
    await model.retry();
    repo.answer([1]);
    await retry;
    expect(repo.calls.length, 2);
    expect(model.error, isNull);
    expect(references(), ['LF-1']);
  });

  test(
    'Next-page retry preserves rows and repeats only the failed page',
    () async {
      await firstPage();
      final request = model.loadMore();
      repo.fail(DeliveryFailure.unavailable);
      await request;
      expect(model.failedToLoadMore, isTrue);
      expect(references(), ['LF-3', 'LF-2']);
      await model.loadMore();
      final retry = model.retry();
      repo.answer([1], total: 3);
      await retry;
      expect(repo.calls.map((q) => q.page), [0, 1, 1]);
      expect(model.failedToLoadMore, isFalse);
      expect(references(), ['LF-3', 'LF-2', 'LF-1']);
    },
  );

  testWidgets('Too long a search blocks requests until the input is fixed', (
    tester,
  ) async {
    model.setSearch('Rabat');
    model.setSearch('x' * 401);
    await model.selectTab(DeliveryTab.active);
    await model.refresh();
    await tester.pump(const Duration(seconds: 1));
    expect(model.phase, DeliveryListPhase.invalidSearch);
    expect(repo.calls, isEmpty);
    model.setSearch('Rabat');
    await tester.pump(DeliveryListController.searchDelay);
    expect(repo.calls.single.search, 'Rabat');
    expect(repo.calls.single.tab, DeliveryTab.active);
    repo.answer([]);
    await tester.pump();
    expect(model.isEmpty, isTrue);
  });

  test('A refresh failure keeps rows and retries page zero', () async {
    await firstPage();
    final request = model.refresh();
    repo.fail(DeliveryFailure.network);
    await request;
    expect(model.failedToLoadMore, isFalse);
    expect(model.items, hasLength(2));
    final retry = model.retry();
    expect(repo.calls.last.page, 0);
    repo.answer([]);
    await retry;
    expect(model.isEmpty, isTrue);
  });

  test(
    'A tab change discards a late successful page from the previous tab',
    () async {
      await firstPage();
      final latePage = model.loadMore();
      final history = model.selectTab(DeliveryTab.history);
      expect(model.items, isEmpty);
      expect(model.totalElements, 0);
      expect(repo.calls.last.tab, DeliveryTab.history);
      expect(repo.calls.last.page, 0);
      repo.answer([]);
      await history;
      repo.answer([1], total: 3, call: 1);
      await latePage;
      expect(model.isEmpty, isTrue);
      expect(model.totalElements, 0);
    },
  );

  testWidgets(
    'Typing invalidates stale errors immediately and sends only the final search',
    (tester) async {
      final previous = model.refresh();
      model.setSearch('Ra');
      repo.fail(DeliveryFailure.network);
      await previous;
      await tester.pump(const Duration(milliseconds: 200));
      model.setSearch('  Rabat ');
      await tester.pump(const Duration(milliseconds: 299));
      expect(repo.calls, hasLength(1));
      expect(model.phase, DeliveryListPhase.waitingForSearch);
      expect(model.error, isNull);
      await tester.pump(const Duration(milliseconds: 1));
      expect(repo.calls.last.search, 'Rabat');
      repo.answer([1]);
      await tester.pump();
      model.setSearch('Rabat');
      await tester.pump(const Duration(seconds: 1));
      expect(repo.calls, hasLength(2));
      expect(references(), ['LF-1']);
    },
  );

  testWidgets(
    'Selecting a tab during debounce keeps the search and cancels the timer',
    (tester) async {
      model.setSearch('LF-2');
      final active = model.selectTab(DeliveryTab.active);
      repo.answer([2]);
      await active;
      await tester.pump(const Duration(seconds: 1));
      expect(repo.calls.single.search, 'LF-2');
      expect(repo.calls.single.tab, DeliveryTab.active);
    },
  );

  test(
    'Relative dates stay fixed across midnight until the next refresh',
    () async {
      final initial = model.applyFilters(
        DeliveryListFilters(
          period: DeliveryPeriod.last7Days,
          statuses: {DeliveryStatus.requested},
          ascending: true,
        ),
      );
      repo.answer([1, 2], total: 3);
      await initial;
      now = DateTime(2026, 12, 25, 0, 1);
      final next = model.loadMore();
      expect(repo.calls.last.createdTo, repo.calls.first.createdTo);
      expect(repo.calls.last.createdFrom, repo.calls.first.createdFrom);
      expect(repo.calls.last.statuses, {DeliveryStatus.requested});
      expect(repo.calls.last.ascending, isTrue);
      repo.answer([3], total: 3);
      await next;
      final refresh = model.refresh();
      expect(repo.calls.last.createdFrom, DateTime(2026, 12, 19).toUtc());
      repo.answer([]);
      await refresh;
    },
  );

  for (final changedTotal in [false, true]) {
    test(
      'Reloads page zero on ${changedTotal ? "total change" : "overlap"} without duplicates',
      () async {
        await firstPage();
        final next = model.loadMore();
        if (changedTotal) {
          repo.answer([], total: 2);
        } else {
          repo.answer([2], total: 3);
        }
        await Future<void>.delayed(Duration.zero);
        expect(repo.calls.map((q) => q.page), [0, 1, 0]);
        repo.answer([4, 3]);
        await next;
        expect(references(), ['LF-4', 'LF-3']);
        expect(model.totalElements, 2);
      },
    );
  }

  test('Unexpected page metadata cannot overwrite the visible list', () async {
    await firstPage();
    final next = model.loadMore();
    repo.answer([1], total: 3, page: 0);
    await next;
    expect(model.error?.failure, DeliveryFailure.invalidResponse);
    expect(references(), ['LF-3', 'LF-2']);
    expect(model.failedToLoadMore, isTrue);
  });

  test(
    'Access loss clears previous deliveries and restarts from page zero',
    () async {
      await firstPage();
      final next = model.loadMore();
      repo.fail(DeliveryFailure.forbidden);
      await next;
      expect(model.items, isEmpty);
      expect(model.totalElements, 0);
      expect(model.error?.failure, DeliveryFailure.forbidden);
      final retry = model.retry();
      expect(repo.calls.last.page, 0);
      repo.answer([]);
      await retry;
    },
  );

  testWidgets('Disposal cancels search and ignores pending responses', (
    tester,
  ) async {
    final other = DeliveryListController(repo);
    final pending = other.refresh();
    other.setSearch('Rabat');
    other.dispose();
    repo.answer([1]);
    await pending;
    await tester.pump(const Duration(seconds: 1));
    expect(repo.calls, hasLength(1));
    expect(other.items, isEmpty);
  });

  test(
    'Real repository sends one authenticated GET with combined filters',
    () async {
      final calls = <http.Request>[];
      final api = ApiClient(
        client: MockClient((request) async {
          calls.add(request);
          return http.Response.bytes(utf8.encode(jsonEncode(v2.page)), 200);
        }),
        accessToken: () => 'test',
        renewAccessToken: () async => null,
      );
      addTearDown(api.close);
      final controller = DeliveryListController(
        DeliveryRepository(DeliveryApiService(api)),
        pageSize: 2,
        initialFilters: DeliveryListFilters(
          tab: DeliveryTab.active,
          search: '  SaLé ',
          statuses: {DeliveryStatus.requested},
        ),
      );
      addTearDown(controller.dispose);
      await controller.refresh();
      final request = calls.single;
      expect(request.method, 'GET');
      expect(request.url.path, '/api/deliveries');
      expect(request.headers['Authorization'], 'Bearer test');
      expect(request.url.queryParameters, {
        'page': '0',
        'size': '2',
        'tab': 'ACTIVE',
        'search': 'SaLé',
        'statuses': 'REQUESTED',
        'sort': 'createdAt,desc',
      });
      expect(controller.items.single.id, v2.id);
      expect(controller.totalElements, 1);
    },
  );
}
