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
import 'package:mobile/features/deliveries/presentation/delivery_cancellation_controller.dart';

import 'v2_fixtures.dart' as v2;

class _Repository extends Fake implements DeliveryRepository {
  final calls = <CancelDelivery>[];
  DeliveryException? failure;
  Completer<Delivery>? pending;

  @override
  Future<Delivery> cancel(CancelDelivery command) async {
    calls.add(command);
    final error = failure;
    if (error != null) throw error;
    final gate = pending;
    if (gate != null) return gate.future;
    return Delivery.fromJson(v2.cancelled);
  }
}

void main() {
  late _Repository repository;
  late DeliveryCancellationController model;
  final requested = Delivery.fromJson(v2.requested);
  final comment = v2.cancellation['comment'] as String;

  setUp(() {
    repository = _Repository();
    model = DeliveryCancellationController(repository, requested);
    addTearDown(model.dispose);
  });

  void review() {
    model.selectReason(CancellationReason.other);
    model.setComment(comment);
    expect(model.beginReview(), isTrue);
  }

  test('No POST without a reason and an explicit review', () async {
    expect(model.phase, CancellationPhase.editing);
    expect(model.canContinue, isFalse);
    expect(model.beginReview(), isFalse);
    model.selectReason(CancellationReason.changeOfPlans);
    expect(model.canContinue, isTrue);
    expect(await model.confirm(), isNull);
    expect(repository.calls, isEmpty);
  });

  test(
    'Other requires nonblank details and changing reason keeps the draft',
    () {
      model.selectReason(CancellationReason.other);
      model.setComment('  ');
      expect(model.commentError, isNotNull);
      expect(model.beginReview(), isFalse);
      model.setComment('  Details  ');
      model.selectReason(CancellationReason.changeOfPlans);
      expect(model.comment, '  Details  ');
      expect(model.canContinue, isTrue);
      model.selectReason(null);
      expect(model.canContinue, isFalse);
    },
  );

  test('The 500 character limit also applies to optional details', () {
    model.selectReason(CancellationReason.noLongerNeeded);
    final text = List.filled(500, 'x').join();
    model.setComment('$text ');
    expect(model.canContinue, isFalse);
    expect(model.commentError, isNotNull);
    model.setComment(text);
    expect(model.commentError, isNull);
    expect(model.beginReview(), isTrue);
    expect(repository.calls, isEmpty);
  });

  test(
    'Started, cancelled and unversioned deliveries never accept a command',
    () async {
      for (final body in [
        v2.pickingUp,
        v2.cancelled,
        {...v2.requested, 'version': null},
        {...v2.requested, 'version': 0},
      ]) {
        final blocked = DeliveryCancellationController(
          repository,
          Delivery.fromJson(body),
        );
        addTearDown(blocked.dispose);
        blocked.selectReason(CancellationReason.changeOfPlans);
        expect(blocked.canEdit, isFalse);
        expect(blocked.beginReview(), isFalse);
        expect(await blocked.confirm(), isNull);
      }
      expect(repository.calls, isEmpty);
    },
  );

  test(
    'Keep delivery preserves input without sending the reviewed command',
    () async {
      review();
      expect(model.beginReview(), isFalse);
      model.setComment('ignored');
      model.selectReason(CancellationReason.changeOfPlans);
      model.keepEditing();
      expect(model.comment, comment);
      expect(model.reason, CancellationReason.other);
      expect(model.canContinue, isTrue);
      expect(await model.confirm(), isNull);
      expect(repository.calls, isEmpty);
      model.setComment('  $comment  ');
      expect(model.beginReview(), isTrue);
      await model.confirm();
      expect(repository.calls.single.toJson(), v2.cancellation);
    },
  );

  test(
    'Double confirmation sends once and returns one navigation result',
    () async {
      final gate = Completer<Delivery>();
      repository.pending = gate;
      review();
      final first = model.confirm();
      expect(model.busy, isTrue);
      expect(await model.confirm(), isNull);
      model.keepEditing();
      expect(model.canEdit, isFalse);
      expect(repository.calls, hasLength(1));
      final result = Delivery.fromJson(v2.cancelled);
      gate.complete(result);
      expect(await first, same(result));
      expect(model.phase, CancellationPhase.completed);
      expect(model.cancelled, same(result));
      expect(model.busy, isFalse);
      expect(await model.confirm(), isNull);
      expect(repository.calls, hasLength(1));
    },
  );

  for (final failure in [
    DeliveryFailure.network,
    DeliveryFailure.unavailable,
    DeliveryFailure.invalidResponse,
  ]) {
    test('$failure keeps the same command for a manual retry', () async {
      repository.failure = DeliveryException(failure);
      review();
      expect(await model.confirm(), isNull);
      expect(model.phase, CancellationPhase.retryable);
      expect(model.error?.failure, failure);
      expect(model.canConfirm, isTrue);
      expect(repository.calls, hasLength(1));
      model.keepEditing();
      model.setComment('different');
      model.selectReason(CancellationReason.changeOfPlans);
      expect(model.beginReview(), isFalse);
      repository.failure = null;
      final result = await model.confirm();
      expect(result?.status, DeliveryStatus.cancelled);
      expect(repository.calls.last, same(repository.calls.first));
      expect(repository.calls.last.toJson(), v2.cancellation);
      expect(model.error, isNull);
    });
  }

  for (final failure in [
    DeliveryFailure.versionConflict,
    DeliveryFailure.idempotencyConflict,
    DeliveryFailure.unauthorized,
    DeliveryFailure.forbidden,
    DeliveryFailure.notFound,
  ]) {
    test('$failure requires a fresh detail without another POST', () async {
      repository.failure = DeliveryException(failure);
      review();
      await model.confirm();
      expect(model.needsRefresh, isTrue);
      expect(model.error?.failure, failure);
      expect(model.canEdit, isFalse);
      model.keepEditing();
      expect(model.beginReview(), isFalse);
      expect(await model.confirm(), isNull);
      expect(repository.calls.single.expectedVersion, requested.version);
      expect(model.cancelled, isNull);
    });
  }

  test('Unknown 409 never falls back to a network retry', () async {
    repository.failure = const DeliveryException(
      DeliveryFailure.unavailable,
      statusCode: 409,
    );
    review();
    await model.confirm();
    expect(model.needsRefresh, isTrue);
    expect(model.canConfirm, isFalse);
    expect(repository.calls, hasLength(1));
  });

  test(
    'A rejected draft needs an edit and a new review before sending',
    () async {
      repository.failure = const DeliveryException(DeliveryFailure.validation);
      review();
      await model.confirm();
      expect(model.canEdit, isTrue);
      expect(model.comment, comment);
      expect(model.beginReview(), isFalse);
      model.setComment(comment);
      expect(model.canContinue, isFalse);
      model.selectReason(CancellationReason.changeOfPlans);
      model.setComment('   ');
      expect(model.beginReview(), isTrue);
      repository.failure = null;
      await model.confirm();
      expect(
        repository.calls.last.commandKey,
        isNot(repository.calls.first.commandKey),
      );
      expect(repository.calls.last.reason, CancellationReason.changeOfPlans);
      expect(repository.calls.last.comment, isNull);
      expect(repository.calls.last.expectedVersion, 1);
    },
  );

  test('Disposal suppresses late notifications and navigation', () async {
    final pending = Completer<Delivery>();
    repository.pending = pending;
    final transient = DeliveryCancellationController(repository, requested);
    transient.selectReason(CancellationReason.changeOfPlans);
    transient.beginReview();
    var notifications = 0;
    transient.addListener(() => notifications++);
    final future = transient.confirm();
    transient.dispose();
    pending.complete(Delivery.fromJson(v2.cancelled));
    expect(await future, isNull);
    expect(notifications, 1);
    expect(await transient.confirm(), isNull);
    expect(repository.calls, hasLength(1));
  });

  test(
    'Real repository retries a lost response with identical body and key',
    () async {
      final requests = <http.Request>[];
      final client = ApiClient(
        client: MockClient((request) async {
          requests.add(request);
          if (requests.length == 1) {
            throw TimeoutException('Response lost');
          }
          return http.Response.bytes(
            utf8.encode(jsonEncode(v2.cancelled)),
            200,
          );
        }),
        accessToken: () => 'test',
        renewAccessToken: () async => null,
      );
      addTearDown(client.close);
      final controller = DeliveryCancellationController(
        DeliveryRepository(DeliveryApiService(client)),
        requested,
      );
      addTearDown(controller.dispose);
      controller.selectReason(CancellationReason.other);
      controller.setComment(comment);
      expect(controller.beginReview(), isTrue);
      expect(requests, isEmpty);
      expect(await controller.confirm(), isNull);
      expect(controller.phase, CancellationPhase.retryable);
      expect(requests, hasLength(1));
      final result = await controller.confirm();
      expect(result?.status, DeliveryStatus.cancelled);
      expect(result?.version, 2);
      expect(requests, hasLength(2));
      final key = requireId(requests.first.headers['Idempotency-Key']!);
      for (final request in requests) {
        expect(request.method, 'POST');
        expect(request.url.path, '/api/deliveries/${v2.id}/cancel');
        expect(request.headers['Authorization'], 'Bearer test');
        expect(request.headers['Idempotency-Key'], key);
        expect(request.bodyBytes, requests.first.bodyBytes);
        expect(jsonDecode(utf8.decode(request.bodyBytes)), v2.cancellation);
      }
    },
  );
}
