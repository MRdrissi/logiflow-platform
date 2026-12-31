import 'dart:async';
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:mobile/core/config/app_config.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/features/deliveries/data/delivery_api_service.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';

import 'v2_fixtures.dart' as v2;

http.Response response(Json body, [int status = 200]) =>
    http.Response.bytes(utf8.encode(jsonEncode(body)), status);

Matcher fails(DeliveryFailure kind) =>
    throwsA(isA<DeliveryException>().having((e) => e.failure, 'failure', kind));

void main() {
  const base = '/api/deliveries';
  final draft = DeliveryDraft.fromJson(v2.draft);
  final requested = Delivery.fromJson(v2.requested);
  late List<http.Request> requests;
  late int renewals;

  setUp(() {
    requests = [];
    renewals = 0;
  });

  DeliveryRepository repository(
    FutureOr<http.Response> Function(http.Request) respond, {
    Duration timeout = const Duration(seconds: 10),
  }) {
    final client = ApiClient(
      client: MockClient((r) async {
        requests.add(r);
        return respond(r);
      }),
      accessToken: () => 'original',
      renewAccessToken: () async {
        renewals++;
        return 'renewed';
      },
      timeout: timeout,
    );
    addTearDown(client.close);
    return DeliveryRepository(DeliveryApiService(client));
  }

  test('Rejects invalid local request data without sending a token', () async {
    final repo = repository((_) => response(v2.quote));
    final pickup = v2.draft['pickup'] as Json;
    final address = pickup['address'] as Json;
    final incomplete = DeliveryDraft.fromJson({
      ...v2.draft,
      'pickup': {
        ...pickup,
        'address': {...address, 'latitude': null},
      },
    });
    await expectLater(
      repo.quote(incomplete),
      fails(DeliveryFailure.validation),
    );
    await expectLater(repo.detail('../me'), fails(DeliveryFailure.validation));
    await expectLater(
      repo.list(const DeliveryQuery(page: -1)),
      fails(DeliveryFailure.validation),
    );
    expect(requests, isEmpty);
  });

  test(
    'Quote preserves both contacts, UTF-8, coordinates, parcel and UTC windows',
    () async {
      final repo = repository((_) => response(v2.quote));
      final quote = await repo.quote(draft);
      final request = requests.single;
      expect(request.method, 'POST');
      expect(request.url.toString(), '${AppConfig.apiBaseUrl}$base/quote');
      expect(request.headers['Authorization'], 'Bearer original');
      expect(request.headers['Content-Type'], contains('application/json'));
      expect(request.headers.containsKey('Idempotency-Key'), isFalse);
      expect(jsonDecode(utf8.decode(request.bodyBytes)), v2.draft);
      expect(quote.draft.destination.address.city, 'Salé');
      expect(quote.draft.pickup.contact.phoneNumber, '+212600000001');
      expect(quote.price.centimes, 3500);
      expect(quote.distanceKm, 6.4);
      expect(quote.estimatedDurationMinutes, 24);
    },
  );

  test('Confirm retries once on 401 with the identical key and body', () async {
    final repo = repository(
      (_) => requests.length == 1
          ? http.Response('', 401)
          : response(v2.requested, 201),
    );
    final quote = DeliveryQuote.fromJson(draft, v2.quote);
    final result = await repo.create(quote);
    expect(renewals, 1);
    expect(requests.map((r) => r.headers['Authorization']), [
      'Bearer original',
      'Bearer renewed',
    ]);
    for (final r in requests) {
      expect(r.url.path, base);
      expect(r.method, 'POST');
      expect(r.headers['Idempotency-Key'], requireId(quote.commandKey));
      expect(jsonDecode(r.body), v2.confirmation);
    }
    expect(result.reference, 'LF-20270110-0042');
    expect(result.status, DeliveryStatus.requested);
    expect(result.canCancel, isTrue);
  });

  test(
    'Timeout leaves retry to the caller and a new quote gets a new UUID',
    () async {
      final repo = repository(
        (_) => requests.length == 1
            ? Completer<http.Response>().future
            : response(v2.requested, 201),
        timeout: const Duration(milliseconds: 50),
      );
      final quote = DeliveryQuote.fromJson(draft, v2.quote);
      await expectLater(repo.create(quote), fails(DeliveryFailure.network));
      expect(requests, hasLength(1));
      await repo.create(quote);
      expect(
        requests.first.headers['Idempotency-Key'],
        requests.last.headers['Idempotency-Key'],
      );
      expect(requests.first.body, requests.last.body);
      expect(
        DeliveryQuote.fromJson(draft, v2.quote).commandKey,
        isNot(quote.commandKey),
      );
    },
  );

  test('Concurrent confirmations share a single command identity', () async {
    final repo = repository((_) => response(v2.requested, 201));
    final quote = DeliveryQuote.fromJson(draft, v2.quote);
    await Future.wait([repo.create(quote), repo.create(quote)]);
    expect(requests.map((r) => r.headers['Idempotency-Key']).toSet(), {
      quote.commandKey,
    });
  });

  test(
    'List encodes repeated statuses, inclusive UTC dates and literal search',
    () async {
      final repo = repository((_) => response(v2.page));
      final page = await repo.list(
        DeliveryQuery(
          tab: DeliveryTab.active,
          size: 2,
          search: '  Salé + A&B  ',
          statuses: DeliveryStatus.values.toSet(),
          createdFrom: DateTime.parse('2027-01-10T13:00:00+01:00'),
          createdTo: DateTime.utc(2027, 1, 11),
        ),
      );
      final r = requests.single;
      expect(r.method, 'GET');
      expect(r.url.path, base);
      expect(r.headers['Authorization'], 'Bearer original');
      expect(r.url.queryParametersAll, {
        'page': ['0'],
        'size': ['2'],
        'tab': ['ACTIVE'],
        'sort': ['createdAt,desc'],
        'statuses': [
          'REQUESTED',
          'SCHEDULED',
          'PICKING_UP',
          'IN_TRANSIT',
          'DELIVERED',
          'FAILED',
          'CANCELLED',
        ],
        'search': ['Salé + A&B'],
        'createdFrom': ['2027-01-10T12:00:00Z'],
        'createdTo': ['2027-01-11T00:00:00Z'],
      });
      expect(page.content.single.id, v2.id);
      expect(page.content.single.destination!.address!.city, 'Salé');
      expect(page.totalElements, 1);
      expect(page.totalPages, 1);
    },
  );

  test('Out-of-range pages retain the filtered totals', () async {
    final repo = repository(
      (_) => response({...v2.page, 'page': 3, 'content': []}),
    );
    final page = await repo.list(
      const DeliveryQuery(page: 3, size: 2, tab: DeliveryTab.history),
    );
    expect(requests.single.url.queryParameters['tab'], 'HISTORY');
    expect(page.content, isEmpty);
    expect(page.page, 3);
    expect(page.totalElements, 1);
  });

  test(
    'Missing historical data remains unknown, including version and price',
    () async {
      final partial = {...v2.requested}
        ..remove('price')
        ..remove('version')
        ..remove('createdAt')
        ..['parcel'] = {'description': 'legacy'}
        ..['pickup'] = {
          'address': {'street': 'Avenue', 'city': 'Rabat', 'countryCode': 'MA'},
        };
      final repo = repository((_) => response(partial));
      final old = await repo.detail(v2.id);
      expect(requests.single.url.path, '$base/${v2.id}');
      expect(old.price, isNull);
      expect(old.pickup!.address!.city, 'Rabat');
      expect(old.pickup!.contact, isNull);
      expect(old.pickup!.address!.latitude, isNull);
      expect(old.parcel, isNull);
      expect(old.createdAt, isNull);
      expect(old.canCancel, isFalse);
      expect(
        () => CancelDelivery(old, CancellationReason.changeOfPlans),
        throwsStateError,
      );
    },
  );

  test(
    'History keeps descending events, tolerates absent legacy dates',
    () async {
      final repo = repository(
        (_) => response(
          requests.length == 1
              ? v2.history
              : {
                  'deliveryId': v2.id,
                  'events': [
                    {'type': 'DeliveryCreated'},
                  ],
                },
        ),
      );
      final history = await repo.history(v2.id);
      expect(requests.single.url.path, '$base/${v2.id}/history');
      expect(history.events.map((e) => e.version), [2, 1]);
      expect(history.events.first.status, DeliveryStatus.cancelled);
      expect(
        history.events.first.occurredAt,
        DateTime.utc(2027, 1, 10, 12, 15),
      );
      final old = await repo.history(v2.id);
      expect(old.events.single.occurredAt, isNull);
      expect(old.events.single.version, isNull);
    },
  );

  test(
    'Cancellation binds reason and version, retry retains its command key',
    () async {
      final repo = repository((_) => response(v2.cancelled));
      final command = CancelDelivery(
        requested,
        CancellationReason.other,
        comment: v2.cancellation['comment'] as String,
      );
      final result = await repo.cancel(command);
      await repo.cancel(command);
      for (final r in requests) {
        expect(r.method, 'POST');
        expect(r.url.path, '$base/${v2.id}/cancel');
        expect(r.headers['Idempotency-Key'], requireId(command.commandKey));
        expect(jsonDecode(r.body), v2.cancellation);
      }
      expect(result.canCancel, isFalse);
      expect(result.cancellation!.reason, CancellationReason.other);
      expect(result.price!.centimes, 3500);
      expect(
        () => CancelDelivery(result, CancellationReason.noLongerNeeded),
        throwsStateError,
      );
      expect(
        CancelDelivery(
          requested,
          CancellationReason.incorrectInformation,
        ).commandKey,
        isNot(command.commandKey),
      );
    },
  );

  test('Stale cancellations are never replayed with a newer version', () async {
    final repo = repository((_) => response(v2.conflict, 409));
    await expectLater(
      repo.cancel(CancelDelivery(requested, CancellationReason.changeOfPlans)),
      fails(DeliveryFailure.versionConflict),
    );
    expect(requests, hasLength(1));
    expect(renewals, 0);
  });

  test(
    'Refused quote retains input for correction and does not create',
    () async {
      final repo = repository((_) => response(v2.notFeasible, 422));
      await expectLater(
        repo.quote(draft),
        throwsA(
          isA<DeliveryException>()
              .having((e) => e.failure, 'failure', DeliveryFailure.notFeasible)
              .having((e) => e.code, 'code', 'DELIVERY_NOT_FEASIBLE')
              .having((e) => e.statusCode, 'status', 422),
        ),
      );
      expect(draft.toJson(), v2.draft);
      expect(requests.single.url.path, '$base/quote');
    },
  );

  for (final (status, code, kind) in [
    (400, 'INVALID_TIME_WINDOW', DeliveryFailure.validation),
    (401, 'UNAUTHORIZED', DeliveryFailure.unauthorized),
    (403, 'FORBIDDEN', DeliveryFailure.forbidden),
    (404, 'DELIVERY_NOT_FOUND', DeliveryFailure.notFound),
    (409, 'QUOTE_INVALID', DeliveryFailure.requote),
    (409, 'QUOTE_MISMATCH', DeliveryFailure.requote),
    (409, 'IDEMPOTENCY_CONFLICT', DeliveryFailure.idempotencyConflict),
    (422, 'ADDRESS_NOT_RESOLVED', DeliveryFailure.addressNotResolved),
    (503, 'ROUTING_SERVICE_UNAVAILABLE', DeliveryFailure.unavailable),
  ]) {
    test('Maps $status $code without exposing server messages', () async {
      final repo = repository(
        (_) => response({'code': code, 'message': 'private'}, status),
      );
      final request = status == 409
          ? repo.create(DeliveryQuote.fromJson(draft, v2.quote))
          : status == 404
          ? repo.detail(v2.id)
          : repo.quote(draft);
      await expectLater(request, fails(kind));
      expect(renewals, status == 401 ? 1 : 0);
      expect(requests.length, status == 401 ? 2 : 1);
    });
  }

  test('Rejects malformed quotes rather than inferring a price', () async {
    for (final body in [
      {...v2.quote, 'price': null},
      {
        ...v2.quote,
        'price': {'amount': 35, 'currency': 'EUR'},
      },
      {
        ...v2.quote,
        'price': {'amount': 2.123, 'currency': 'MAD'},
      },
      {...v2.quote, 'quoteId': 'invalid'},
      {...v2.quote, 'estimatedDurationMinutes': -1},
    ]) {
      await expectLater(
        repository((_) => response(body)).quote(draft),
        fails(DeliveryFailure.invalidResponse),
      );
    }
    expect(
      MadPrice.fromJson({'amount': 35.07, 'currency': 'MAD'}).centimes,
      3507,
    );
  });

  test(
    'Rejects an unexpected creation status or malformed success body',
    () async {
      final quote = DeliveryQuote.fromJson(draft, v2.quote);
      for (final r in [
        response(v2.requested),
        response({}, 201),
        http.Response('invalid', 201),
      ]) {
        await expectLater(
          repository((_) => r).create(quote),
          fails(DeliveryFailure.invalidResponse),
        );
      }
    },
  );

  test('Invalid filters and cancellation input fail before HTTP', () {
    expect(() => const DeliveryQuery(size: 101).toQuery(), throwsArgumentError);
    expect(
      () => DeliveryQuery(
        createdFrom: DateTime.utc(2027),
        createdTo: DateTime.utc(2026),
      ).toQuery(),
      throwsArgumentError,
    );
    for (final comment in [null, '  ', 'a' * 501]) {
      expect(
        () => CancelDelivery(
          requested,
          CancellationReason.other,
          comment: comment,
        ),
        throwsArgumentError,
      );
    }
    expect(
      CancelDelivery(
        requested,
        CancellationReason.other,
        comment: 'a' * 500,
      ).comment,
      hasLength(500),
    );
  });

  test('30-minute window spans midnight and phone leading zeros survive', () {
    final window = TimeWindow.around(DateTime.utc(2027, 1, 1));
    expect(window.toJson(), {
      'startAt': '2026-12-31T23:45:00Z',
      'endAt': '2027-01-01T00:15:00Z',
    });
    expect(
      const Contact(
        fullName: 'Test',
        phoneNumber: '0600000001',
      ).toJson()['phoneNumber'],
      '0600000001',
    );
  });
}
