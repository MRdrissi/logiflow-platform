import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/data/delivery_api_service.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';
import 'package:mobile/features/deliveries/presentation/screens/my_deliveries_screen.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_list_card.dart';

import 'v2_fixtures.dart' as v2;

void main() {
  final calls = <Uri>[];
  final opened = <Delivery>[];

  http.Response page(int total, {int index = 0, bool cancelled = false}) {
    final body = {
      'page': index,
      'size': 20,
      'totalElements': total,
      'totalPages': (total + 19) ~/ 20,
      'content': [
        for (var i = index * 20; i < total && i < (index + 1) * 20; i++)
          {
            ...(cancelled ? v2.cancelled : v2.requested),
            'id':
                'a18a512b-7f91-44ac-8f07-${(i + 1).toString().padLeft(12, '0')}',
            'reference': 'LF-${i + 1}',
          },
      ],
    };
    return http.Response.bytes(utf8.encode(jsonEncode(body)), 200);
  }

  Future<void> show(
    WidgetTester tester, {
    FutureOr<http.Response> Function(Uri)? reply,
    DeliveryTab tab = DeliveryTab.all,
    Future<void> Function(Delivery)? onView,
    double scale = 1,
    Size size = const Size(390, 844),
    bool settle = true,
  }) async {
    calls.clear();
    opened.clear();
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = size;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final api = ApiClient(
      client: MockClient((request) async {
        calls.add(request.url);
        return reply == null ? page(1) : await reply(request.url);
      }),
      accessToken: () => 'test',
      renewAccessToken: () async => null,
    );
    addTearDown(api.close);
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        home: Scaffold(
          body: MediaQuery(
            data: MediaQueryData(
              size: size,
              textScaler: TextScaler.linear(scale),
            ),
            child: MyDeliveriesScreen(
              deliveries: DeliveryRepository(DeliveryApiService(api)),
              initialTab: tab,
              onViewDelivery:
                  onView ?? (delivery) async => opened.add(delivery),
            ),
          ),
        ),
      ),
    );
    if (settle) await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, Finder target) async {
    await tester.ensureVisible(target);
    await tester.pumpAndSettle();
    await tester.tap(target);
    await tester.pumpAndSettle();
  }

  Future<void> search(WidgetTester tester, String text) async {
    await tester.enterText(find.byType(TextField), text);
    await tester.pump(const Duration(milliseconds: 350));
    await tester.pumpAndSettle();
  }

  testWidgets('Shows a loading state then the first authenticated list page', (
    tester,
  ) async {
    final pending = Completer<http.Response>();
    await show(tester, reply: (_) => pending.future, settle: false);
    await tester.pump();
    expect(find.byType(CircularProgressIndicator), findsOneWidget);
    expect(find.text('No deliveries yet'), findsNothing);
    pending.complete(page(1));
    await tester.pumpAndSettle();
    expect(calls.single.path, '/api/deliveries');
    expect(calls.single.queryParameters, {
      'page': '0',
      'size': '20',
      'tab': 'ALL',
      'sort': 'createdAt,desc',
    });
    expect(find.text('My deliveries'), findsOneWidget);
    expect(find.text('1 delivery'), findsOneWidget);
    expect(find.text('LF-1'), findsOneWidget);
    expect(find.text('Most recent'), findsOneWidget);
    expect(find.text('Load more'), findsNothing);
  });

  testWidgets(
    'Initial Active tab, History and All each show the right empty state',
    (tester) async {
      await show(tester, tab: DeliveryTab.active, reply: (_) => page(0));
      expect(find.text('No active deliveries'), findsOneWidget);
      await tap(tester, find.text('History'));
      expect(find.text('No past deliveries'), findsOneWidget);
      await tap(tester, find.text('All'));
      await tap(tester, find.text('All'));
      expect(find.text('No deliveries yet'), findsOneWidget);
      expect(calls.map((uri) => uri.queryParameters['tab']), [
        'ACTIVE',
        'HISTORY',
        'ALL',
      ]);
    },
  );

  testWidgets('Search is debounced and survives changing tabs', (tester) async {
    await show(
      tester,
      reply: (uri) =>
          page(1, cancelled: uri.queryParameters['tab'] == 'HISTORY'),
    );
    await tester.enterText(find.byType(TextField), 'Sa');
    await tester.pump(const Duration(milliseconds: 150));
    expect(calls, hasLength(1));
    await search(tester, ' SaLé ');
    expect(calls, hasLength(2));
    expect(calls.last.queryParameters['search'], 'SaLé');
    await tap(tester, find.text('History'));
    expect(calls.last.queryParameters['search'], 'SaLé');
    expect(find.text('Cancelled'), findsOneWidget);
    await tap(tester, find.byTooltip('Clear search'));
    expect(calls.last.queryParameters.containsKey('search'), isFalse);
    expect(calls.last.queryParameters['tab'], 'HISTORY');
  });

  testWidgets(
    'Applying filters combines criteria and clearing them keeps the tab',
    (tester) async {
      await show(tester, tab: DeliveryTab.active, reply: (_) => page(0));
      await search(tester, 'Rabat');
      await tap(tester, find.byTooltip('Filters'));
      await tap(tester, find.text('Pending'));
      await tap(tester, find.text('Last 7 days'));
      await tap(tester, find.text('Oldest first'));
      expect(calls, hasLength(2));
      await tap(tester, find.text('Apply filters'));
      expect(calls, hasLength(3));
      final params = calls.last.queryParameters;
      expect(params['search'], 'Rabat');
      expect(params['tab'], 'ACTIVE');
      expect(params['statuses'], 'REQUESTED');
      expect(params['sort'], 'createdAt,asc');
      expect(params['createdFrom'], isNotNull);
      expect(params['createdTo'], isNotNull);
      expect(find.text('No matching deliveries'), findsOneWidget);
      expect(find.text('Oldest first'), findsOneWidget);
      await tap(tester, find.text('Clear search and filters'));
      expect(calls.last.queryParameters, {
        'page': '0',
        'size': '20',
        'tab': 'ACTIVE',
        'sort': 'createdAt,desc',
      });
      expect(find.text('No active deliveries'), findsOneWidget);
      expect(find.text('Rabat'), findsNothing);
    },
  );

  testWidgets('Dismissing filters does not reload or change the current list', (
    tester,
  ) async {
    await show(tester);
    await tap(tester, find.byTooltip('Filters'));
    await tap(tester, find.text('Cancelled'));
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(calls, hasLength(1));
    expect(find.text('LF-1'), findsOneWidget);
  });

  testWidgets('An invalid search cannot fetch data and clearing it recovers', (
    tester,
  ) async {
    await show(tester);
    await search(tester, 'x' * 401);
    expect(find.text('Use at most 400 characters.'), findsOneWidget);
    expect(calls, hasLength(1));
    expect(find.byType(DeliveryListCard), findsNothing);
    await tap(tester, find.byTooltip('Clear search'));
    expect(calls, hasLength(2));
    expect(find.text('LF-1'), findsOneWidget);
  });

  testWidgets(
    'Only one card expands and double tap opens the selected delivery once',
    (tester) async {
      final pending = Completer<void>();
      await show(
        tester,
        reply: (_) => page(2),
        onView: (delivery) {
          opened.add(delivery);
          return pending.future;
        },
      );
      await tap(tester, find.text('LF-1'));
      await tap(tester, find.text('LF-2'));
      expect(find.text('View delivery'), findsOneWidget);
      expect(opened, isEmpty);
      final view = find.text('View delivery');
      await tester.tap(view);
      await tester.tap(view);
      await tester.pump();
      expect(opened.single.reference, 'LF-2');
      pending.complete();
      await tester.pumpAndSettle();
      expect(find.text('View delivery'), findsOneWidget);
      expect(calls, hasLength(1));
    },
  );

  testWidgets(
    'First-load error can be retried without exposing the response body',
    (tester) async {
      await show(
        tester,
        reply: (_) => calls.length == 1
            ? http.Response('internal diagnostic', 503)
            : page(1),
      );
      expect(find.text('Could not load deliveries.'), findsOneWidget);
      expect(find.textContaining('internal diagnostic'), findsNothing);
      expect(find.text('No deliveries yet'), findsNothing);
      await tap(tester, find.text('Retry'));
      expect(calls.map((uri) => uri.queryParameters['page']), ['0', '0']);
      expect(find.text('LF-1'), findsOneWidget);
    },
  );

  testWidgets('Refresh preserves visible rows on failure then replaces them', (
    tester,
  ) async {
    await show(
      tester,
      reply: (_) => switch (calls.length) {
        1 => page(1),
        2 => http.Response('', 503),
        _ => page(2),
      },
    );
    await tap(tester, find.byTooltip('Refresh deliveries'));
    expect(find.text('Could not refresh deliveries.'), findsOneWidget);
    expect(find.text('LF-1'), findsOneWidget);
    await tap(tester, find.text('Retry'));
    expect(find.text('2 deliveries'), findsOneWidget);
    expect(find.text('LF-2'), findsOneWidget);
  });

  testWidgets('Pull to refresh works even with an empty list', (tester) async {
    await show(tester, reply: (_) => page(calls.length - 1));
    await tester.drag(find.byType(CustomScrollView), const Offset(0, 420));
    await tester.pumpAndSettle();
    expect(calls, hasLength(2));
    expect(find.text('LF-1'), findsOneWidget);
  });

  testWidgets('Scrolling loads the next page once and retries only that page', (
    tester,
  ) async {
    await show(
      tester,
      reply: (uri) {
        if (uri.queryParameters['page'] == '0') return page(21);
        return calls.length == 2 ? http.Response('', 503) : page(21, index: 1);
      },
    );
    expect(find.text('21 deliveries'), findsOneWidget);
    for (var i = 0; i < 12 && calls.length == 1; i++) {
      await tester.drag(find.byType(CustomScrollView), const Offset(0, -380));
      await tester.pumpAndSettle();
    }
    expect(calls, hasLength(2));
    expect(find.text('Could not load more deliveries.'), findsOneWidget);
    await tap(tester, find.text('Retry'));
    expect(calls.map((uri) => uri.queryParameters['page']), ['0', '1', '1']);
    expect(find.text('LF-20'), findsOneWidget);
    expect(find.text('LF-21'), findsOneWidget);
    expect(find.text('Load more'), findsNothing);
  });

  testWidgets('Large text and a short viewport allow scrolling to the list', (
    tester,
  ) async {
    await show(tester, size: const Size(320, 410), scale: 2);
    expect(tester.takeException(), isNull);
    await tester.scrollUntilVisible(
      find.text('LF-1'),
      140,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.pumpAndSettle();
    expect(find.text('LF-1').hitTestable(), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
