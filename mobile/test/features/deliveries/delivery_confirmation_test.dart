import 'dart:async';
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/features/deliveries/data/delivery_api_service.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';
import 'package:mobile/features/deliveries/presentation/delivery_confirmation.dart';

import 'v2_fixtures.dart' as v2;

void main() {
  late List<http.Request> calls;
  late DeliveryQuote quote;

  setUp(() {
    calls = [];
    quote = DeliveryQuote.fromJson(DeliveryDraft.fromJson(v2.draft), v2.quote);
  });

  DeliveryConfirmation controller(Future<http.Response> Function() reply) {
    final api = ApiClient(
      client: MockClient((request) async {
        calls.add(request);
        return reply();
      }),
      accessToken: () => 'test',
      renewAccessToken: () async => null,
    );
    addTearDown(api.close);
    final model = DeliveryConfirmation(
      DeliveryRepository(DeliveryApiService(api)),
      quote,
    );
    addTearDown(model.dispose);
    return model;
  }

  http.Response created() =>
      http.Response.bytes(utf8.encode(jsonEncode(v2.requested)), 201);

  test('Review sends nothing and repeated confirmation creates once', () async {
    final pending = Completer<http.Response>();
    final model = controller(() => pending.future);
    expect(calls, isEmpty);
    final first = model.confirm();
    expect(model.busy, isTrue);
    expect(await model.confirm(), isNull);
    pending.complete(created());
    final result = await first;
    expect(result?.reference, v2.requested['reference']);
    expect(model.created, same(result));
    expect(model.busy, isFalse);
    expect(await model.confirm(), isNull);
    expect(calls.single.method, 'POST');
    expect(calls.single.url.path, '/api/deliveries');
    expect(jsonDecode(utf8.decode(calls.single.bodyBytes)), v2.confirmation);
  });

  test('Retry after lost response uses the same key and payload', () async {
    final model = controller(() async {
      if (calls.length == 1) throw TimeoutException('No response');
      return created();
    });
    expect(await model.confirm(), isNull);
    expect(model.error?.failure, DeliveryFailure.network);
    expect(model.canConfirm, isTrue);
    expect(model.quote, same(quote));
    expect(await model.confirm(), isNotNull);
    expect(model.error, isNull);
    expect(calls, hasLength(2));
    expect(calls.first.bodyBytes, calls.last.bodyBytes);
    for (final request in calls) {
      expect(request.headers['Idempotency-Key'], quote.commandKey);
    }
  });

  for (final code in ['QUOTE_INVALID', 'QUOTE_MISMATCH']) {
    test('$code requires a fresh review before another attempt', () async {
      final model = controller(
        () async => http.Response(jsonEncode({'code': code}), 409),
      );
      expect(await model.confirm(), isNull);
      expect(model.needsNewQuote, isTrue);
      expect(model.canConfirm, isFalse);
      expect(model.quote.draft, same(quote.draft));
      expect(await model.confirm(), isNull);
      expect(calls, hasLength(1));
    });
  }
}
