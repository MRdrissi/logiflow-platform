import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:latlong2/latlong.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/features/client/presentation/screens/client_home_screen.dart';
import 'package:mobile/features/deliveries/data/delivery_api_service.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/presentation/delivery_form.dart';
import 'package:mobile/features/deliveries/presentation/screens/new_delivery_screen.dart';
import 'package:mobile/features/driver/presentation/screens/driver_home_screen.dart';

import '../driver/simulated_driver_gateway.dart';
import 'v2_fixtures.dart' as v2;

void main() {
  test('Uses the beginning of the pickup window and positive measurements', () {
    final center = DateTime.utc(2030, 1, 1, 10);
    expect(pickupInPast(center, DateTime.utc(2030, 1, 1, 9, 45)), isFalse);
    expect(pickupInPast(center, DateTime.utc(2030, 1, 1, 9, 46)), isTrue);
    expect(measurement('2,5'), 2.5);
    for (final v in ['', '0', '-1', 'NaN', 'Infinity']) {
      expect(measurement(v), isNull);
    }
  });

  testWidgets(
    'Opening then discarding the form only reads the two home summaries',
    (tester) async {
      final calls = <http.Request>[];
      final api = ApiClient(
        client: MockClient((request) async {
          calls.add(request);
          if (request.method != 'GET') return http.Response('', 500);
          return http.Response(
            jsonEncode({
              ...v2.emptyPage,
              'size': int.parse(request.url.queryParameters['size']!),
            }),
            200,
          );
        }),
        accessToken: () => 'test',
        renewAccessToken: () async => null,
      );
      addTearDown(api.close);
      final repo = DeliveryRepository(DeliveryApiService(api));
      await tester.pumpWidget(
        MaterialApp(
          home: ClientHomeScreen(
            deliveries: repo,
            profileCard: const SizedBox.shrink(),
            refreshCount: 0,
            onRefresh: () {},
            onSignOut: () {},
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('Deliveries'), findsOneWidget);
      expect(calls, hasLength(2));
      await tester.tap(find.text('Create delivery'));
      await tester.pumpAndSettle();

      final screen = tester.widget<NewDeliveryScreen>(
        find.byType(NewDeliveryScreen),
      );
      expect(screen.deliveries, same(repo));
      expect(find.text('Pickup information'), findsOneWidget);
      await tester.enterText(find.byKey(const ValueKey('Sender name')), 'Amal');
      await tester.tap(find.byTooltip('Close'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Keep editing'));
      await tester.pumpAndSettle();
      expect(find.text('Amal'), findsOneWidget);
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      await tester.tap(find.text('Discard'));
      await tester.pumpAndSettle();
      expect(find.text('Client Dashboard'), findsOneWidget);
      expect(find.byType(NewDeliveryScreen), findsNothing);
      expect(calls, hasLength(2));
      expect(calls.map((r) => r.method), everyElement('GET'));
      expect(calls.map((r) => r.url.path), everyElement('/api/deliveries'));
      expect(
        calls.map((r) => r.url.queryParameters['tab']),
        unorderedEquals(['ACTIVE', 'HISTORY']),
      );
    },
  );

  testWidgets('Driver home never offers the creation of a delivery', (
    tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        home: DriverHomeScreen(
          repository: SimulatedDriverGateway().repository(),
          profileCard: const SizedBox.shrink(),
          refreshCount: 0,
          onRefresh: () {},
          onSignOut: () {},
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('Hello, Youssef!'), findsOneWidget);
    expect(find.text('Create delivery'), findsNothing);
  });

  testWidgets(
    'Keeps input, rejects invalid values and quotes once per attempt',
    (tester) async {
      final calls = <http.Request>[];
      final pending = Completer<http.Response>();
      final api = ApiClient(
        client: MockClient((request) async {
          calls.add(request);
          if (calls.length == 1) {
            return http.Response(jsonEncode(v2.notFeasible), 422);
          }
          return pending.future;
        }),
        accessToken: () => 'test',
        renewAccessToken: () async => null,
      );
      addTearDown(api.close);
      final repo = DeliveryRepository(DeliveryApiService(api));
      var point = 0;
      var hour = 9;
      await tester.pumpWidget(
        MaterialApp(
          home: Builder(
            builder: (ctx) => Scaffold(
              body: TextButton(
                onPressed: () => Navigator.of(ctx).push<Delivery>(
                  MaterialPageRoute<Delivery>(
                    builder: (_) => NewDeliveryScreen(
                      deliveries: repo,
                      choosePin: (_, _) async => point++ == 0
                          ? const LatLng(34.016, -6.835)
                          : const LatLng(34.038, -6.807),
                      chooseTime: (_, _) async =>
                          DateTime.utc(2099, 1, 11, ++hour),
                    ),
                  ),
                ),
                child: const Text('Start'),
              ),
            ),
          ),
        ),
      );
      Future<void> tap(String text) async {
        final target = find.text(text).last;
        await tester.ensureVisible(target);
        await tester.pumpAndSettle();
        await tester.tap(target);
        await tester.pumpAndSettle();
      }

      Future<void> enter(String label, String value) async {
        final target = find.byKey(ValueKey(label));
        await tester.ensureVisible(target);
        await tester.enterText(target, value);
        await tester.pumpAndSettle();
      }

      await tap('Start');
      await tap('Continue');
      expect(find.text('Required'), findsWidgets);
      for (final pickup in [true, false]) {
        final label = pickup ? 'Pickup' : 'Drop-off';
        await enter(
          pickup ? 'Sender name' : 'Recipient name',
          pickup ? 'Amal' : 'Sami',
        );
        await enter('Phone number', '0600000001');
        await enter(
          '$label address',
          pickup ? 'Avenue Mohammed V' : 'Avenue Hassan II',
        );
        await enter('City', pickup ? 'Rabat' : 'Salé');
        await tap('Select location on map');
        await tap('$label date & time');
        await tester.tap(find.text('Continue'));
        await tester.tap(find.text('Continue'));
        await tester.pumpAndSettle();
        expect(tester.takeException(), isNull);
      }
      await tap('Back');
      expect(find.text('Sami'), findsOneWidget);
      await tap('Continue');
      await tap('Package category');
      await tap('Documents');
      await enter('Description', 'Signed documents');
      await enter('Weight', '0');
      await enter('Length', '32');
      await enter('Width', '24');
      await enter('Height', '2');
      await tap('Calculate price');
      expect(find.text('Enter a positive value'), findsOneWidget);
      expect(calls, isEmpty);
      await enter('Weight', '0,5');
      await tap('Calculate price');
      expect(find.textContaining('Check the route'), findsOneWidget);
      expect(find.text('Signed documents'), findsOneWidget);
      await enter('Width', '22');
      final calculate = find.text('Calculate price');
      await tester.tap(calculate);
      await tester.tap(calculate);
      await tester.pump();
      expect(calls, hasLength(2));
      for (final r in calls) {
        expect(r.method, 'POST');
        expect(r.url.path, '/api/deliveries/quote');
        expect(r.headers.containsKey('Idempotency-Key'), isFalse);
      }
      final refused = jsonDecode(utf8.decode(calls.first.bodyBytes));
      expect(refused['parcel']['widthCm'], 24);
      final body = jsonDecode(utf8.decode(calls.last.bodyBytes));
      expect(body['pickup']['contact']['fullName'], 'Amal');
      expect(body['destination']['contact']['fullName'], 'Sami');
      expect(body['destination']['address']['city'], 'Salé');
      expect(body['pickup']['address']['latitude'], 34.016);
      expect(body['destination']['address']['longitude'], -6.807);
      expect(body['pickup']['timeWindow']['endAt'], '2099-01-11T10:15:00Z');
      expect(
        body['destination']['timeWindow']['startAt'],
        '2099-01-11T10:45:00Z',
      );
      expect(
        body['destination']['timeWindow']['endAt'],
        '2099-01-11T11:15:00Z',
      );
      expect(body['parcel']['widthCm'], 22);
      expect(body['parcel']['weightKg'], 0.5);
      expect(body['pickup']['timeWindow']['startAt'], '2099-01-11T09:45:00Z');
      pending.complete(http.Response(jsonEncode(v2.quote), 200));
      await tester.pumpAndSettle();
      expect(find.textContaining('35.00 MAD'), findsOneWidget);
      expect(find.text('Review & confirmation'), findsOneWidget);
      expect(calls, hasLength(2));
      final editPickup = find.byKey(const ValueKey('edit-pickup'));
      await tester.ensureVisible(editPickup);
      await tester.pumpAndSettle();
      await tester.tap(editPickup);
      await tester.pumpAndSettle();
      expect(find.text('Pickup information'), findsOneWidget);
      expect(find.text('Amal'), findsOneWidget);
      await enter('City', 'Casablanca');
      expect(find.text('Select location on map'), findsOneWidget);
      await tester.tap(find.byTooltip('Close'));
      await tester.pumpAndSettle();
      await tap('Keep editing');
      expect(find.text('Casablanca'), findsOneWidget);
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      await tap('Discard');
      expect(find.text('Start'), findsOneWidget);
      expect(calls, hasLength(2));
    },
  );
}
