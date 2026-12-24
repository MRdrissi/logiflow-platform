import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:mobile/core/config/app_config.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/data/delivery_api_service.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';
import 'package:mobile/features/deliveries/presentation/screens/review_delivery_screen.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_review_cards.dart';

import 'v2_fixtures.dart' as v2;

void main() {
  late List<http.Request> calls;
  late List<DeliveryReviewResult?> results;
  late DeliveryQuote quote;
  final action = find.byKey(const ValueKey('review-action'));

  http.Response reply(Json body, int status) =>
      http.Response.bytes(utf8.encode(jsonEncode(body)), status);

  Future<void> open(
    WidgetTester tester,
    Future<http.Response> Function() respond,
  ) async {
    calls = [];
    results = [];
    quote = DeliveryQuote.fromJson(DeliveryDraft.fromJson(v2.draft), v2.quote);
    final api = ApiClient(
      client: MockClient((request) async {
        calls.add(request);
        return respond();
      }),
      accessToken: () => 'test',
      renewAccessToken: () async => null,
    );
    addTearDown(api.close);
    final repository = DeliveryRepository(DeliveryApiService(api));

    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(320, 568);
    addTearDown(tester.view.resetDevicePixelRatio);
    addTearDown(tester.view.resetPhysicalSize);
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        home: Scaffold(
          body: Builder(
            builder: (context) => TextButton(
              onPressed: () async {
                results.add(
                  await ReviewDeliveryScreen.open(
                    context,
                    deliveries: repository,
                    quote: quote,
                  ),
                );
              },
              child: const Text('Review'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Review'));
    await tester.pumpAndSettle();
    expect(find.text('Review & confirmation'), findsOneWidget);
    expect(find.text('Confirm delivery'), findsOneWidget);
    expect(calls, isEmpty);
  }

  testWidgets('Edit returns the selected section without creating a delivery', (
    tester,
  ) async {
    await open(tester, () async => throw StateError('Unexpected request'));
    final edit = find.byKey(const ValueKey('edit-drop-off'));
    await tester.ensureVisible(edit);
    await tester.tap(edit);
    await tester.pumpAndSettle();
    expect((results.single as EditDelivery).section, ReviewSection.dropoff);
    expect(calls, isEmpty);
  });

  testWidgets('Back returns to Package without making an API call', (
    tester,
  ) async {
    await open(tester, () async => throw StateError('Unexpected request'));
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect((results.single as EditDelivery).section, ReviewSection.package);
    expect(calls, isEmpty);
  });

  testWidgets('Double tap sends one POST and blocks back until 201', (
    tester,
  ) async {
    final pending = Completer<http.Response>();
    await open(tester, () => pending.future);
    await tester.tap(action);
    await tester.tap(action);
    await tester.pump();
    expect(calls.single.method, 'POST');
    expect(
      calls.single.url.toString(),
      '${AppConfig.apiBaseUrl}/api/deliveries',
    );
    expect(calls.single.headers['Idempotency-Key'], quote.commandKey);
    expect(tester.widget<FilledButton>(action).onPressed, isNull);
    expect(
      tester
          .widget<TextButton>(find.byKey(const ValueKey('edit-pickup')))
          .onPressed,
      isNull,
    );
    await tester.binding.handlePopRoute();
    await tester.pump();
    expect(results, isEmpty);
    pending.complete(reply(v2.requested, 201));
    await tester.pumpAndSettle();
    expect(
      (results.single as DeliveryCreated).delivery.reference,
      v2.requested['reference'],
    );
    expect(calls, hasLength(1));
  });

  testWidgets('Lost response keeps the same request and allows a safe retry', (
    tester,
  ) async {
    await open(tester, () async {
      if (calls.length == 1) throw TimeoutException('Lost response');
      return reply(v2.requested, 201);
    });
    await tester.tap(action);
    await tester.pumpAndSettle();
    expect(find.text('Retry confirmation'), findsOneWidget);
    expect(find.text('Amal Test'), findsOneWidget);
    await tester.tap(find.text('Back'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Stay'));
    await tester.pumpAndSettle();
    await tester.tap(action);
    await tester.pumpAndSettle();
    expect(calls, hasLength(2));
    expect(calls.first.bodyBytes, calls.last.bodyBytes);
    expect(calls.last.headers['Idempotency-Key'], quote.commandKey);
    expect(results.single, isA<DeliveryCreated>());
  });

  testWidgets(
    'Expired quote refreshes price and waits for a new explicit confirmation',
    (tester) async {
      const freshId = '3ce4c56f-f306-4856-8557-d3a21cf94509';
      const price = {'amount': 48.25, 'currency': 'MAD'};
      await open(
        tester,
        () async => switch (calls.length) {
          1 => reply({'code': 'QUOTE_INVALID'}, 409),
          2 => reply({...v2.quote, 'quoteId': freshId, 'price': price}, 200),
          _ => reply({...v2.requested, 'price': price}, 201),
        },
      );
      await tester.tap(action);
      await tester.pumpAndSettle();
      expect(find.text('Get new price'), findsOneWidget);
      await tester.tap(action);
      await tester.pumpAndSettle();
      expect(calls, hasLength(2));
      expect(calls.last.url.path, '/api/deliveries/quote');
      expect(calls.last.headers.containsKey('Idempotency-Key'), isFalse);
      expect(jsonDecode(utf8.decode(calls.last.bodyBytes)), v2.draft);
      expect(find.text('48.25 MAD').hitTestable(), findsOneWidget);
      expect(find.text('Confirm delivery'), findsOneWidget);
      expect(results, isEmpty);
      await tester.tap(action);
      await tester.pumpAndSettle();
      expect(calls, hasLength(3));
      expect(calls.last.url.path, '/api/deliveries');
      expect(calls.last.headers['Idempotency-Key'], isNotNull);
      expect(calls.last.headers['Idempotency-Key'], isNot(quote.commandKey));
      expect(jsonDecode(utf8.decode(calls.last.bodyBytes))['quoteId'], freshId);
      expect(results.single, isA<DeliveryCreated>());
    },
  );

  testWidgets('A 422 preserves the review and permits editing', (tester) async {
    await open(tester, () async => reply(v2.notFeasible, 422));
    await tester.tap(action);
    await tester.pumpAndSettle();
    expect(find.textContaining('Check the route'), findsOneWidget);
    expect(tester.widget<FilledButton>(action).onPressed, isNull);
    expect(find.text('Amal Test'), findsOneWidget);
    final edit = find.byKey(const ValueKey('edit-pickup'));
    await tester.ensureVisible(edit);
    await tester.tap(edit);
    await tester.pumpAndSettle();
    expect((results.single as EditDelivery).section, ReviewSection.pickup);
    expect(calls, hasLength(1));
  });
}
