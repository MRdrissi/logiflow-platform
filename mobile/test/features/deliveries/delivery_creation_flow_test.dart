import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:latlong2/latlong.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/client/presentation/screens/client_home_screen.dart';
import 'package:mobile/features/deliveries/data/delivery_api_service.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/deliveries/presentation/screens/delivery_detail_screen.dart';
import 'package:mobile/features/deliveries/presentation/screens/new_delivery_screen.dart';
import 'package:mobile/features/deliveries/presentation/screens/review_delivery_screen.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_confirmed_dialog.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_fields.dart';

import 'v2_fixtures.dart' as v2;

const _create = '/api/deliveries';
const _quote = '$_create/quote';
const _freshId = '3ce4c56f-f306-4856-8557-d3a21cf94509';
const _reference = 'LF-20990110-0047';

Json _body(http.Request request) =>
    jsonDecode(utf8.decode(request.bodyBytes)) as Json;

http.Response _reply(Json json, int status) =>
    http.Response.bytes(utf8.encode(jsonEncode(json)), status);

/// Exercises the production navigation, repository and JSON serialization.
/// Only the transport and the values returned by the native/map pickers are fake.
class _Flow {
  final WidgetTester tester;
  final calls = <http.Request>[];
  final summaries = <http.Request>[];
  final detailReads = <String>[];
  Json? created;
  final navigator = GlobalKey<NavigatorState>();
  _Flow(this.tester);

  Future<void> open({bool loseFirstResponse = false}) async {
    var quotes = 0;
    var confirmations = 0;
    final api = ApiClient(
      client: MockClient((request) async {
        if (request.method == 'GET') {
          const detailPath = '$_create/${v2.id}';
          if (request.url.path == detailPath ||
              request.url.path == '$detailPath/history') {
            detailReads.add(request.url.path);
            expect(request.headers['Authorization'], 'Bearer test');
            if (request.url.path == detailPath) return _reply(created!, 200);
            return _reply({
              'deliveryId': v2.id,
              'events': [(v2.history['events'] as List).last],
            }, 200);
          }
          summaries.add(request);
          expect(request.url.path, _create);
          final active = request.url.queryParameters['tab'] == 'ACTIVE';
          final latest = created;
          return _reply({
            ...v2.emptyPage,
            'size': active ? 2 : 1,
            if (active && latest != null) ...{
              'content': [latest],
              'totalElements': 1,
              'totalPages': 1,
            },
          }, 200);
        }
        calls.add(request);
        expect(request.method, 'POST');
        if (request.url.path == _quote) {
          expect(request.headers.containsKey('Idempotency-Key'), isFalse);
          quotes++;
          return _reply({
            ...v2.quote,
            if (quotes > 1) 'quoteId': _freshId,
            if (quotes > 1) 'price': {'amount': 48.25, 'currency': 'MAD'},
          }, 200);
        }
        expect(request.url.path, _create);
        expect(request.headers['Idempotency-Key'], isNotEmpty);
        confirmations++;
        if (loseFirstResponse && confirmations == 1) {
          throw TimeoutException('Lost response');
        }
        final payload = _body(request);
        final delivery = <String, dynamic>{
          ...v2.requested,
          'reference': _reference,
          'pickup': payload['pickup'],
          'destination': payload['destination'],
          'parcel': payload['parcel'],
          if (payload['quoteId'] == _freshId)
            'price': {'amount': 48.25, 'currency': 'MAD'},
        };
        created = delivery;
        return _reply(delivery, 201);
      }),
      accessToken: () => 'test',
      renewAccessToken: () async => null,
    );
    addTearDown(api.close);
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(720, 1100);
    addTearDown(tester.view.resetDevicePixelRatio);
    addTearDown(tester.view.resetPhysicalSize);
    await tester.pumpWidget(
      MaterialApp(
        navigatorKey: navigator,
        theme: AppTheme.light,
        home: ClientHomeScreen(
          deliveries: DeliveryRepository(DeliveryApiService(api)),
          profileCard: const SizedBox.shrink(),
          refreshCount: 0,
          onRefresh: () {},
          onSignOut: () {},
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(summaries, hasLength(2));
    expect(
      summaries.map((r) => r.url.queryParameters['tab']),
      unorderedEquals(['ACTIVE', 'HISTORY']),
    );
    await tap('Create delivery');
    await _stop(true);
    await _stop(false);
    await tap('Package category');
    await tap('Documents');
    await enter('Description', 'Signed documents');
    await enter('Weight', '0,5');
    await enter('Length', '32');
    await enter('Width', '24');
    await enter('Height', '2');
    expect(calls, isEmpty);
    await tap('Calculate price');
    expect(find.byType(ReviewDeliveryScreen), findsOneWidget);
    expect(find.text('35.00 MAD'), findsOneWidget);
    expectPaths([_quote]);
  }

  Future<void> tap(String text) => press(find.text(text).last);

  Future<void> press(Finder target) async {
    await tester.ensureVisible(target);
    await tester.pumpAndSettle();
    await tester.tap(target);
    await tester.pumpAndSettle();
  }

  Future<void> enter(String label, String value) async {
    final field = find.byKey(ValueKey(label));
    await tester.ensureVisible(field);
    await tester.enterText(field, value);
    await tester.pumpAndSettle();
  }

  Future<void> _stop(bool pickup) async {
    await enter(
      pickup ? 'Sender name' : 'Recipient name',
      pickup ? 'Amal' : 'Sami',
    );
    await enter('Phone number', '0600000001');
    await enter(
      pickup ? 'Pickup address' : 'Drop-off address',
      pickup ? 'Avenue Mohammed V' : 'Avenue Hassan II',
    );
    await enter('City', pickup ? 'Rabat' : 'Salé');

    // Set both picker results without opening the map or the calendar.
    final stop = tester.widget<StopFields>(find.byType(StopFields)).stop;
    stop.location = pickup
        ? const LatLng(34.016, -6.835)
        : const LatLng(34.038, -6.807);
    stop.center = DateTime.utc(2099, 1, 11, pickup ? 10 : 11);
    tester
        .state<FormFieldState<LatLng>>(find.byType(FormField<LatLng>))
        .didChange(stop.location);
    tester
        .state<FormFieldState<DateTime>>(find.byType(FormField<DateTime>))
        .didChange(stop.center);
    await tester.pumpAndSettle();
    await tap('Continue');
  }

  void expectPaths(List<String> paths) =>
      expect(calls.map((r) => r.url.path), orderedEquals(paths));

  void expectClosedForm() {
    expect(find.byType(NewDeliveryScreen, skipOffstage: false), findsNothing);
    expect(
      find.byType(ReviewDeliveryScreen, skipOffstage: false),
      findsNothing,
    );
  }

  void expectConfirmation() {
    expectClosedForm();
    expect(find.byType(DeliveryConfirmedDialog), findsOneWidget);
    expect(find.text(_reference), findsOneWidget);
  }

  void expectHome() {
    expectClosedForm();
    expect(find.byType(DeliveryConfirmedDialog), findsNothing);
    expect(find.byType(DeliveryDetailScreen), findsNothing);
    expect(find.text('Client Dashboard'), findsOneWidget);
    expect(navigator.currentState!.canPop(), isFalse);
    if (created == null) {
      expect(summaries, hasLength(2));
      expect(find.text(_reference), findsNothing);
    } else {
      expect(summaries, hasLength(4));
      expect(
        summaries.skip(2).map((r) => r.url.queryParameters['tab']),
        unorderedEquals(['ACTIVE', 'HISTORY']),
      );
      expect(find.text(_reference), findsOneWidget);
    }
  }
}

void main() {
  testWidgets(
    'One explicit creation opens details then returns directly home',
    (tester) async {
      final flow = _Flow(tester);
      await flow.open();
      await flow.tap('Confirm delivery');
      flow.expectPaths([_quote, _create]);
      expect(_body(flow.calls.last), {
        ..._body(flow.calls.first),
        'quoteId': v2.quote['quoteId'],
      });
      flow.expectConfirmation();
      expect(flow.detailReads, isEmpty);
      await flow.tap('View delivery');
      expect(flow.detailReads, [
        '$_create/${v2.id}',
        '$_create/${v2.id}/history',
      ]);
      expect(find.byType(DeliveryDetailScreen), findsOneWidget);
      expect(find.text(_reference), findsOneWidget);
      expect(find.text('35.00 MAD'), findsOneWidget);
      await flow.tap('Package information');
      expect(find.text('Signed documents'), findsOneWidget);
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      flow.expectHome();
      flow.expectPaths([_quote, _create]);
    },
  );

  testWidgets('Editing drop-off requotes and confirms only the updated draft', (
    tester,
  ) async {
    final flow = _Flow(tester);
    await flow.open();
    await flow.press(find.byKey(const ValueKey('edit-drop-off')));
    expect(find.text('Drop-off information'), findsOneWidget);
    expect(find.text('Sami'), findsOneWidget);
    await flow.enter('Recipient name', 'Nadia');
    await flow.tap('Continue');
    expect(find.text('Signed documents'), findsOneWidget);
    flow.expectPaths([_quote]);
    await flow.tap('Calculate price');
    flow.expectPaths([_quote, _quote]);
    expect(find.text('48.25 MAD'), findsOneWidget);
    final edited = _body(flow.calls.last);
    expect(edited['destination']['contact']['fullName'], 'Nadia');
    expect(edited['pickup'], _body(flow.calls.first)['pickup']);
    expect(edited['parcel'], _body(flow.calls.first)['parcel']);
    await flow.tap('Confirm delivery');
    expect(_body(flow.calls.last), {...edited, 'quoteId': _freshId});
    flow.expectConfirmation();
    await flow.tap('Back to home');
    flow.expectHome();
    flow.expectPaths([_quote, _quote, _create]);
  });

  testWidgets('Lost response keeps one command and produces one confirmation', (
    tester,
  ) async {
    final flow = _Flow(tester);
    await flow.open(loseFirstResponse: true);
    await flow.tap('Confirm delivery');
    flow.expectPaths([_quote, _create]);
    expect(find.byType(DeliveryConfirmedDialog), findsNothing);
    expect(find.byType(ReviewDeliveryScreen), findsOneWidget);
    await flow.tap('Retry confirmation');
    flow.expectPaths([_quote, _create, _create]);
    final first = flow.calls[1];
    final retry = flow.calls[2];
    expect(retry.headers['Idempotency-Key'], first.headers['Idempotency-Key']);
    expect(retry.bodyBytes, first.bodyBytes);
    flow.expectConfirmation();
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    flow.expectHome();
    flow.expectPaths([_quote, _create, _create]);
  });

  testWidgets('Back to Package then discard makes no creation request', (
    tester,
  ) async {
    final flow = _Flow(tester);
    await flow.open();
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(find.text('Package information'), findsOneWidget);
    expect(find.text('Signed documents'), findsOneWidget);
    await flow.press(find.byTooltip('Close'));
    await flow.tap('Discard');
    flow.expectHome();
    flow.expectPaths([_quote]);
  });
}
