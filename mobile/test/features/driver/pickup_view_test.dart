import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/driver/domain/driver_route.dart';
import 'package:mobile/features/driver/presentation/driver_labels.dart';
import 'package:mobile/features/driver/presentation/route_controller.dart';
import 'package:mobile/features/driver/presentation/screens/driver_home_screen.dart';
import 'package:mobile/features/driver/presentation/widgets/pickup_view.dart';

import 'driver_fixtures.dart' as fixtures;
import 'simulated_driver_gateway.dart';

/// DRV-04, with the state rules of the simulated Gateway.
void main() {
  const missionPath = '/api/drivers/me/missions/${fixtures.deliveryId}';
  const pickupPath = '/api/deliveries/${fixtures.deliveryId}/pickup';
  late SimulatedDriverGateway gateway;

  setUp(() {
    gateway = SimulatedDriverGateway()
      ..now = DateTime.now().toUtc()
      ..setAvailability('AVAILABLE');
    gateway.missions.single
      ..['status'] = 'ACKNOWLEDGED'
      ..['acknowledgedAt'] = '2027-01-10T12:02:00Z';
  });

  Future<void> tap(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  Future<void> openPickup(WidgetTester tester) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        home: DriverHomeScreen(
          repository: gateway.repository(),
          profileCard: const Text('Profile card'),
          refreshCount: 0,
          onRefresh: () {},
          onSignOut: () {},
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tap(tester, find.text('Route'));
    await tap(tester, find.text('View stop'));
  }

  Future<void> wait(WidgetTester tester, int seconds) async {
    await tester.pump(Duration(seconds: seconds));
    await tester.pumpAndSettle();
  }

  Future<void> openCode(WidgetTester tester) async {
    gateway.missions.single['pickupRequestedAt'] = '2027-01-11T09:00:00Z';
    gateway.acceptDeparture(fixtures.deliveryId);
    await openPickup(tester);
    await tap(tester, find.text('Arrived at pickup'));
    await tap(tester, find.text('Parcel matches the details'));
    await tap(tester, find.text('Continue to code'));
  }

  Future<void> enter(WidgetTester tester, String code) async {
    await tester.enterText(find.byType(TextField), code);
    await tester.pumpAndSettle();
    await tap(tester, find.text('Confirm pickup').last);
  }

  bool enabled(WidgetTester tester, String label) =>
      tester
          .widget<ButtonStyleButton>(
            find.ancestor(
              of: find.text(label),
              matching: find.bySubtype<ButtonStyleButton>(),
            ),
          )
          .onPressed !=
      null;

  List<String> posts() => [
    for (final request in gateway.requests)
      if (request.method == 'POST') request.url.path,
  ];

  testWidgets('Departure, arrival, check, code and collection', (tester) async {
    await openPickup(tester);
    expect(find.text('Pickup details'), findsOneWidget);
    expect(
      find.text('#LF-20270110-0042 · RT-038 · Stop 1 of 2'),
      findsOneWidget,
    );
    expect(find.text('Scheduled'), findsOneWidget);
    expect(find.text('Amal Test'), findsOneWidget);
    expect(find.text('Call on arrival.'), findsOneWidget);
    expect(find.text('40 × 30 × 10 cm'), findsOneWidget);

    await tap(tester, find.text('Start pickup'));
    await wait(tester, 2);
    expect(find.text('Picking up'), findsOneWidget);

    await tap(tester, find.text('Arrived at pickup'));
    expect(find.text('Check pickup'), findsOneWidget);
    expect(find.text('Arrived at ${clockLabel(gateway.now)}'), findsOneWidget);
    expect(find.text('Camera'), findsOneWidget);
    expect(enabled(tester, 'Continue to code'), isFalse);
    await tap(tester, find.text('Parcel matches the details'));
    await tap(tester, find.text('Continue to code'));

    expect(enabled(tester, 'Confirm pickup'), isFalse);
    await enter(tester, '482913');
    expect(find.text('Pickup complete'), findsOneWidget);
    expect(find.text('1 of 2 stops completed'), findsOneWidget);
    expect(find.text('1 parcel on board · 2.5 kg'), findsOneWidget);
    expect(posts(), [
      '$missionPath/start-pickup',
      '$pickupPath/arrival',
      '$pickupPath/confirmation',
    ]);
    expect(
      jsonDecode(
        gateway.requests.lastWhere((request) => request.method == 'POST').body,
      ),
      {'code': '482913'},
    );

    await tap(tester, find.text('View next stop'));
    expect(find.text('Drop-off details'), findsOneWidget);
    await tap(tester, find.text('Home'));
    expect(find.text('Route RT-038'), findsOneWidget);
    expect(find.text('1 of 2 stops completed'), findsOneWidget);
  });

  testWidgets('A departure is shown only once it is accepted', (tester) async {
    gateway.acceptsDepartures = false;
    await openPickup(tester);
    await tap(tester, find.text('Start pickup'));
    await wait(tester, 2);
    expect(
      find.text('Waiting for confirmation. Do not leave yet.'),
      findsOneWidget,
    );
    expect(find.text('Scheduled'), findsOneWidget);
    expect(enabled(tester, 'Starting pickup...'), isFalse);
    expect(find.text('Arrived at pickup'), findsNothing);

    gateway.acceptDeparture(fixtures.deliveryId);
    await wait(tester, 2);
    expect(enabled(tester, 'Arrived at pickup'), isTrue);
    expect(posts(), hasLength(1));
  });

  testWidgets('A cancellation saved first refuses the departure', (
    tester,
  ) async {
    gateway.acceptsDepartures = false;
    await openPickup(tester);
    await tap(tester, find.text('Start pickup'));
    gateway.removeMission(fixtures.deliveryId);
    await wait(tester, 2);
    expect(find.text('Assignment removed'), findsOneWidget);
    expect(find.text('Cancelled by the client'), findsOneWidget);
    expect(find.text('View updated route'), findsOneWidget);
  });

  testWidgets('A refused departure gives its reason', (tester) async {
    for (final (code, message) in [
      ('STOP_NOT_NEXT', 'This is not your next stop.'),
      ('ROUTE_NOT_STARTED', 'This route is planned for another day.'),
      ('DRIVER_OFFLINE', 'Start your shift on Home'),
    ]) {
      gateway.intercept = (request) async =>
          request.url.path.endsWith('/start-pickup')
          ? SimulatedDriverGateway.error(409, code)
          : gateway.answer(request);
      await openPickup(tester);
      await tap(tester, find.text('Start pickup'));
      expect(find.textContaining(message), findsOneWidget);
      expect(enabled(tester, 'Start pickup'), isTrue);
      // The reason stays until the next action of the driver.
      await wait(tester, 30);
      expect(find.textContaining(message), findsOneWidget);
      await tester.pumpWidget(const SizedBox());
    }
  });

  testWidgets('After a failed attempt, the driver waits for the next one', (
    tester,
  ) async {
    final next = gateway.now.add(const Duration(minutes: 30));
    gateway.missions.single['nextAttemptAt'] = next.toIso8601String();
    gateway.pickup['status'] = 'PICKING_UP';
    await openPickup(tester);
    expect(find.text('Next attempt from ${clockLabel(next)}.'), findsOneWidget);
    expect(enabled(tester, 'Start pickup'), isFalse);
  });

  testWidgets('Wrong codes show the attempts left, then ask for another code', (
    tester,
  ) async {
    await openCode(tester);
    await enter(tester, '000000');
    expect(find.text('This code is not correct.'), findsOneWidget);
    expect(find.text('Retry'), findsNothing);
    expect(find.text('2'), findsOneWidget);
    expect(find.text('000000'), findsNothing);
    await enter(tester, '000000');
    await enter(tester, '000000');
    expect(find.textContaining('blocked after three errors'), findsOneWidget);
    expect(tester.widget<TextField>(find.byType(TextField)).enabled, isFalse);

    // Another code is possible one minute after the previous one.
    (gateway.pickup['code'] as Map)['resendAt'] = '2027-01-01T00:00:00Z';
    await wait(tester, 30);
    await tap(tester, find.text('Resend code (3 left)'));
    expect(find.textContaining('blocked after three errors'), findsNothing);
    expect(tester.widget<TextField>(find.byType(TextField)).enabled, isTrue);
    expect(find.textContaining('Resend code in '), findsOneWidget);
    await enter(tester, '482913');
    expect(find.text('Pickup complete'), findsOneWidget);
  });

  testWidgets('An expired code is announced, and the limit of resends too', (
    tester,
  ) async {
    await openCode(tester);
    (gateway.pickup['code'] as Map)
      ..['expiresAt'] = '2020-01-01T00:00:00Z'
      ..['resendsLeft'] = 0;
    await wait(tester, 30);
    expect(find.text('Expired'), findsOneWidget);
    expect(enabled(tester, 'No other code can be sent'), isFalse);
  });

  testWidgets('After a lost answer, the same code can be confirmed again', (
    tester,
  ) async {
    await openCode(tester);
    var lost = false;
    gateway.intercept = (request) async {
      final answer = gateway.answer(request);
      if (!request.url.path.endsWith('/confirmation') || lost) return answer;
      lost = true;
      throw http.ClientException('lost');
    };
    await enter(tester, '482913');
    expect(find.textContaining('Unable to reach the server.'), findsOneWidget);
    expect(find.text('Retry'), findsOneWidget);
    expect(find.text('482913'), findsOneWidget);
    await tap(tester, find.text('Confirm pickup').last);
    expect(find.text('Pickup complete'), findsOneWidget);
    expect(find.textContaining('Unable to reach the server.'), findsNothing);
  });

  testWidgets('Repeated taps send one command', (tester) async {
    await openPickup(tester);
    final pending = Completer<http.Response>();
    gateway.intercept = (_) => pending.future;
    await tester.tap(find.text('Start pickup'));
    await tester.pump();
    await tester.tap(find.text('Starting pickup...'));
    await tester.pump();
    expect(posts(), hasLength(1));
    gateway.intercept = null;
    pending.complete(SimulatedDriverGateway.json(gateway.missions.single));
    await tester.pumpAndSettle();
  });

  testWidgets('The screen opens again at the step of the server', (
    tester,
  ) async {
    await openCode(tester);
    await tap(tester, find.byType(BackButton));
    await tap(tester, find.text('View stop'));
    expect(find.text('Check pickup'), findsOneWidget);
    expect(posts(), hasLength(1));
  });

  testWidgets('An assignment not acknowledged opens its details first', (
    tester,
  ) async {
    gateway.missions.single
      ..['status'] = 'ASSIGNED'
      ..['acknowledgedAt'] = null;
    await openPickup(tester);
    expect(find.text('New assignment'), findsOneWidget);
    expect(find.text('Start pickup'), findsNothing);
  });

  testWidgets('A lost access hides the sender', (tester) async {
    await openPickup(tester);
    gateway.intercept = (_) async =>
        SimulatedDriverGateway.error(404, 'DELIVERY_NOT_FOUND');
    await wait(tester, 30);
    expect(find.text('This assignment is not available.'), findsOneWidget);
    expect(find.text('Amal Test'), findsNothing);
  });

  testWidgets('Calls the sender, or shows the number', (tester) async {
    final route = RouteController(gateway.repository());
    addTearDown(route.dispose);
    await route.refresh();
    final stop = DriverRoute.fromJson(
      jsonDecode(
        gateway
            .answer(
              http.Request('GET', Uri.parse('http://x/api/drivers/me/route'))
                ..headers['Authorization'] = 'Bearer t',
            )
            .body,
      ) as Map<String, dynamic>,
    ).nextStop!;
    final calls = <Uri>[];
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        home: Scaffold(
          body: PickupView(
            repository: gateway.repository(),
            stop: stop,
            route: route,
            onClosed: (_) {},
            onViewRoute: () {},
            onViewStop: (_) async {},
            onReport: () {},
            open: (uri) async {
              calls.add(uri);
              return false;
            },
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tap(tester, find.text('Call sender'));
    expect(calls.single.toString(), 'tel:+212600000001');
    expect(find.textContaining('Dial +212600000001.'), findsOneWidget);
  });

  testWidgets('Fits a narrow screen with a large text', (tester) async {
    tester.view
      ..physicalSize = const Size(320, 640)
      ..devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearAllTestValues);
    await openCode(tester);
    await enter(tester, '482913');
    expect(find.text('Pickup complete'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
