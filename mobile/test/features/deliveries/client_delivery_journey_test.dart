import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/client/presentation/screens/client_home_screen.dart';
import 'package:mobile/features/deliveries/data/delivery_api_service.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/presentation/screens/cancellation_success_screen.dart';
import 'package:mobile/features/deliveries/presentation/screens/delivery_detail_screen.dart';

import 'v2_fixtures.dart' as v2;

const _created = {
  'type': 'DeliveryCreated',
  'status': 'REQUESTED',
  'version': 1,
  'occurredAt': '2027-01-10T12:00:00Z',
};
const _assigned = {
  'type': 'DeliveryAssigned',
  'status': 'SCHEDULED',
  'version': 2,
  'occurredAt': '2027-01-10T12:05:00Z',
};
const _pickupStarted = {
  'type': 'DeliveryPickupStarted',
  'status': 'PICKING_UP',
  'version': 3,
  'occurredAt': '2027-01-11T09:30:00Z',
};
const _collected = {
  'type': 'DeliveryCollected',
  'status': 'IN_TRANSIT',
  'version': 5,
  'occurredAt': '2027-01-11T10:08:00Z',
};
const _completed = {
  'type': 'DeliveryCompleted',
  'status': 'DELIVERED',
  'version': 9,
  'occurredAt': '2027-01-11T11:02:00Z',
};
const _failed = {
  'type': 'DeliveryFailed',
  'status': 'FAILED',
  'version': 9,
  'occurredAt': '2027-01-11T12:02:00Z',
};
const _cancelled = {
  'type': 'DeliveryCancelled',
  'status': 'CANCELLED',
  'version': 3,
  'occurredAt': '2027-01-10T12:15:00Z',
};

/// One delivery on a simulated server. The list omits the driver, as the API.
class _Server {
  Map<String, dynamic> delivery = v2.requested;
  List<Map<String, dynamic>> events = [_created];
  final commands = <http.Request>[];

  /// Set when the driver leaves first: the cancellation is then refused.
  (Map<String, dynamic>, List<Map<String, dynamic>>)? departure;

  Future<http.Response> answer(http.Request request) async {
    final path = request.url.path;
    if (request.method == 'POST') {
      expect(path, '/api/deliveries/${v2.id}/cancel');
      commands.add(request);
      if (departure case (final departed, final steps)) {
        delivery = departed;
        events = steps;
        return _json({
          'status': 409,
          'code': 'INVALID_DELIVERY_STATE',
          'message': 'The delivery can no longer be cancelled.',
          'path': path,
          'timestamp': '2027-01-11T09:30:01Z',
        }, 409);
      }
      delivery = {...v2.cancelled, 'version': 3};
      events = [_cancelled, _assigned, _created];
      return _json(delivery);
    }
    if (path.endsWith('/history')) {
      return _json({'deliveryId': v2.id, 'events': events});
    }
    if (path == '/api/deliveries/${v2.id}') return _json(delivery);
    expect(path, '/api/deliveries');
    final tab = request.url.queryParameters['tab'];
    final closed = [
      'DELIVERED',
      'FAILED',
      'CANCELLED',
    ].contains(delivery['status']);
    final matches = tab == 'ALL' || (tab == 'HISTORY' ? closed : !closed);
    return _json({
      'content': [
        if (matches) {...delivery}..remove('driver'),
      ],
      'page': 0,
      'size': int.parse(request.url.queryParameters['size']!),
      'totalElements': matches ? 1 : 0,
      'totalPages': matches ? 1 : 0,
    });
  }

  static http.Response _json(Object body, [int status = 200]) =>
      http.Response.bytes(utf8.encode(jsonEncode(body)), status);
}

Future<void> _open(WidgetTester tester, _Server server) async {
  final api = ApiClient(
    client: MockClient(server.answer),
    accessToken: () => 'test',
    renewAccessToken: () async => null,
  );
  addTearDown(api.close);
  await tester.pumpWidget(
    MaterialApp(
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
}

Future<void> _tap(WidgetTester tester, String text) async {
  final target = find.text(text);
  await tester.ensureVisible(target.first);
  await tester.pumpAndSettle();
  await tester.tap(target.first);
  await tester.pumpAndSettle();
}

Future<void> _openDetail(WidgetTester tester) async {
  await _tap(tester, 'Deliveries');
  await _tap(tester, 'LF-20270110-0042');
  await _tap(tester, 'View delivery');
  expect(find.byType(DeliveryDetailScreen), findsOneWidget);
}

/// US-03-08 for the client, with the real HTTP layer.
void main() {
  // CLI-05: the actions allowed in each state.
  for (final (body, events, label, contact, cancel) in [
    (v2.requested, [_created], 'Pending', false, true),
    (v2.scheduled, [_assigned, _created], 'Scheduled', true, true),
    (
      v2.pickingUp,
      [_pickupStarted, _assigned, _created],
      'Picking up',
      true,
      false,
    ),
    (
      v2.inTransit,
      [_collected, _pickupStarted, _assigned, _created],
      'In transit',
      true,
      false,
    ),
    (
      v2.delivered,
      [_completed, _collected, _pickupStarted, _assigned, _created],
      'Delivered',
      false,
      false,
    ),
    (
      v2.failed,
      [_failed, _collected, _pickupStarted, _assigned, _created],
      'Failed',
      false,
      false,
    ),
    (
      {...v2.cancelled, 'version': 3},
      [_cancelled, _assigned, _created],
      'Cancelled',
      false,
      false,
    ),
  ]) {
    testWidgets('$label offers only its own actions', (tester) async {
      await _open(
        tester,
        _Server()
          ..delivery = body
          ..events = events,
      );
      await _openDetail(tester);
      expect(find.text(label), findsWidgets);
      expect(
        find.byTooltip('Contact driver'),
        contact ? findsOneWidget : findsNothing,
      );
      expect(
        find.text('Cancel delivery'),
        cancel ? findsOneWidget : findsNothing,
      );
      // CLI-06 opens with EPIC-05: the button is visible but disabled.
      final track = find.widgetWithText(
        FilledButton,
        'Track delivery (coming soon)',
      );
      if (label == 'Picking up' || label == 'In transit') {
        expect(tester.widget<FilledButton>(track).onPressed, isNull);
      } else {
        expect(track, findsNothing);
      }
      expect(
        find.text('Delivery completed'),
        label == 'Delivered' ? findsOneWidget : findsNothing,
      );
    });
  }

  // CLI-07: the driver leaves while the client fills in the form.
  for (final (departed, events, label) in [
    (v2.pickingUp, [_pickupStarted, _assigned, _created], 'Picking up'),
    (
      v2.inTransit,
      [_collected, _pickupStarted, _assigned, _created],
      'In transit',
    ),
  ]) {
    testWidgets('A cancellation refused by the server shows $label', (
      tester,
    ) async {
      final server = _Server()
        ..delivery = v2.scheduled
        ..events = [_assigned, _created];
      await _open(tester, server);
      await _openDetail(tester);
      await _tap(tester, 'Cancel delivery');
      await _tap(tester, 'Change of plans');
      await _tap(tester, 'Continue');
      server.departure = (departed, events);
      await _tap(tester, 'Confirm cancellation');

      expect(find.byType(DeliveryDetailScreen), findsOneWidget);
      expect(find.text(label), findsOneWidget);
      expect(find.textContaining('can no longer be cancelled'), findsOneWidget);
      expect(find.text('Cancel delivery'), findsNothing);
      expect(server.commands, hasLength(1));

      // The list behind the detail shows the new status too.
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      expect(find.byType(DeliveryDetailScreen), findsNothing);
      expect(find.text(label), findsOneWidget);
      expect(find.text('Scheduled'), findsNothing);
    });
  }

  testWidgets('Pending, assignment, then cancellation in Scheduled', (
    tester,
  ) async {
    final server = _Server();
    await _open(tester, server);
    await _openDetail(tester);
    expect(find.text('Not assigned yet'), findsOneWidget);

    // The system assigns a driver: the client opens the delivery again.
    server
      ..delivery = v2.scheduled
      ..events = [_assigned, _created];
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    // The card stays open in the list.
    await _tap(tester, 'View delivery');
    expect(find.text('Youssef A.'), findsOneWidget);

    await _tap(tester, 'Cancel delivery');
    await _tap(tester, 'Change of plans');
    await _tap(tester, 'Continue');
    await _tap(tester, 'Confirm cancellation');
    expect(find.byType(CancellationSuccessScreen), findsOneWidget);
    final command = server.commands.single;
    expect(jsonDecode(command.body)['expectedVersion'], 2);
    expect(
      command.headers.keys.map((k) => k.toLowerCase()),
      contains('idempotency-key'),
    );
  });
}
