import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/driver/presentation/screens/driver_home_screen.dart';

import 'driver_fixtures.dart' as fixtures;
import 'simulated_driver_gateway.dart';

/// US-04-07, scenarios INC-014 and INC-018 of the SFD, each in one session.
void main() {
  /// The commands received by the Gateway, in order.
  List<String> commands(SimulatedDriverGateway gateway) => [
    for (final request in gateway.requests)
      if (request.method == 'POST') request.url.path,
  ];

  Map<String, dynamic> historyEntry(String outcome, DateTime endedAt) => {
    'type': 'DELIVERY',
    'deliveryId': fixtures.deliveryId,
    'reference': 'LF-20270110-0042',
    'outcome': outcome,
    'endedAt': endedAt.toIso8601String(),
    'route': {'reference': 'RT-038', 'date': '2027-01-11'},
    'pickupCity': 'Rabat',
    'destinationCity': 'Salé',
    'completedStops': null,
  };

  testWidgets('INC-014: two devices hand over the parcel of a broken vehicle', (
    tester,
  ) async {
    tester.view
      ..physicalSize = const Size(820, 900)
      ..devicePixelRatio = 1;
    addTearDown(tester.view.reset);

    final now = DateTime.now().toUtc();
    final omarGateway = SimulatedDriverGateway()
      ..now = now
      ..driver = {
        ...fixtures.driver,
        'firstName': 'Omar',
        'lastName': 'Idrissi',
      }
      ..collect(fixtures.deliveryId);
    final saraGateway = SimulatedDriverGateway()
      ..now = now
      ..driver = {...fixtures.driver, 'firstName': 'Sara', 'lastName': 'Amrani'}
      ..missions.clear()
      ..dropOff = {
        ...fixtures.dropOffStep,
        'deliveryId': fixtures.transferredId,
        'reference': 'LF-20270110-0077',
      }
      ..setAvailability('AVAILABLE');

    final omar = _Device(tester, 'Omar');
    final sara = _Device(tester, 'Sara');
    await tester.pumpWidget(
      Directionality(
        textDirection: TextDirection.ltr,
        child: Row(children: [omar.show(omarGateway), sara.show(saraGateway)]),
      ),
    );
    await tester.pumpAndSettle();

    await omar.tap('Report an incident');
    await omar.choose('Incident type', 'Vehicle breakdown');
    await omar.tap('Submit report');
    expect(omar.text('Route interrupted'), findsOneWidget);
    expect(omar.text('View handoff'), findsNothing);

    // The system chooses Sara, whose route changes.
    omarGateway
      ..decide('TRANSFER_ASSIGNED', driver: 'Sara Amrani')
      ..transfer = {...fixtures.transfer};
    saraGateway.receiveFromOmar();
    await omar.wait(30);
    await omar.tap('View handoff');

    await sara.tap('View updated route');
    expect(sara.text('View stop'), findsNothing);
    await sara.tap('Acknowledge update');
    await sara.tap('View stop');
    expect(sara.enabled('Confirm receipt'), isFalse);

    // Each device learns the confirmation of the other by reading the server.
    await omar.tap('Confirm handover');
    expect(omar.textContaining('until Sara confirms'), findsOneWidget);
    expect(sara.enabled('Confirm receipt'), isFalse);
    saraGateway.handOver();
    await sara.wait(5);
    await sara.tap('Confirm receipt');
    expect(omar.text('Handoff complete'), findsNothing);

    omarGateway
      ..transfer = null
      ..removeMission(fixtures.deliveryId, status: 'REASSIGNED')
      ..history.add(historyEntry('TRANSFERRED', now));
    saraGateway.resume(arrival: now.add(const Duration(minutes: 27)), delay: 8);
    await sara.wait(5);
    expect(omar.text('Handoff complete'), findsOneWidget);
    expect(sara.text('Delivery resumed'), findsOneWidget);
    expect(sara.text('8 min late'), findsOneWidget);
    await sara.tap('View next stop');
    expect(sara.text('Start drop-off'), findsOneWidget);

    await omar.tap('History');
    expect(omar.text('Transferred'), findsOneWidget);

    // Each driver sent only the own confirmation, once.
    const api = '/api/drivers/me';
    expect(commands(omarGateway), [
      '$api/incidents',
      '$api/transfers/${fixtures.deliveryId}/confirm-handover',
    ]);
    // The repeated receipt asks whether the delivery has resumed.
    expect(commands(saraGateway).toSet(), {
      '$api/missions/${fixtures.transferredId}/acknowledge',
      '$api/transfers/${fixtures.transferredId}/confirm-receipt',
    });
  });

  testWidgets('INC-018: two absences, the return and the history', (
    tester,
  ) async {
    final gateway = SimulatedDriverGateway()
      ..now = DateTime.now().toUtc()
      ..collect(fixtures.deliveryId);
    final mission = gateway.missions.first;
    final device = _Device(tester, 'Youssef');
    await tester.pumpWidget(device.show(gateway));
    await tester.pumpAndSettle();

    /// The driver waited [minutes] at the door.
    void waited(int minutes) {
      final at = gateway.now
          .subtract(Duration(minutes: minutes))
          .toIso8601String();
      gateway.dropOff['arrivedAt'] = at;
      mission['dropOffReachedAt'] = at;
    }

    Future<void> reportAbsence() async {
      await device.tap('Report an incident');
      await device.choose('Incident type', 'Recipient unavailable');
      await device.tap('Submit report');
    }

    await device.tap('View stop');
    await device.tap('Start drop-off');
    await device.wait(2);
    await device.tap('Arrived at drop-off');
    waited(11);
    await device.tap('Home');
    await device.tap('View stop');
    await reportAbsence();

    // First absence: the system plans another attempt, already possible here.
    gateway.decide(
      'ATTEMPT_RESCHEDULED',
      attempt: 1,
      nextAttemptAt: gateway.now,
    );
    mission
      ..['nextAttemptAt'] = gateway.now.toIso8601String()
      ..['dropOffRequestedAt'] = null
      ..['dropOffStartedAt'] = null
      ..['dropOffReachedAt'] = null;
    gateway.dropOff
      ..['startedAt'] = null
      ..['arrivedAt'] = null
      ..['code'] = null;
    await device.wait(2);
    expect(device.text('View return'), findsNothing);

    // Second absence: only the return is left.
    await device.tap('Home');
    await device.tap('View stop');
    await device.tap('Start drop-off');
    await device.wait(2);
    await device.tap('Arrived at drop-off');
    waited(11);
    await device.tap('Home');
    await device.tap('View stop');
    await reportAbsence();
    gateway
      ..decide('ATTEMPTS_EXHAUSTED', attempt: 2)
      ..decide('RETURN_PLANNED')
      ..requireReturn(fixtures.deliveryId);
    await device.wait(2);
    await device.tap('View return');
    expect(device.text('2 of 2'), findsOneWidget);
    expect(device.text('Still on board'), findsOneWidget);

    await device.tap('View return stop');
    await device.tap('Start return');
    await device.wait(2);
    await device.tap('Arrived at sender');
    await tester.enterText(find.byType(TextField), gateway.smsCode);
    await tester.pumpAndSettle();
    await device.tap('Confirm return');
    expect(device.text('Return complete'), findsOneWidget);

    gateway
      ..history.add(historyEntry('FAILED', gateway.now))
      ..historyDetails[fixtures.deliveryId] = {
        ...fixtures.historyDetails,
        'outcome': 'FAILED',
        'endedAt': gateway.now.toIso8601String(),
        'incidents': <Object>[],
        'transfer': null,
      };
    final sent = commands(gateway);
    await device.tap('History');
    expect(device.text('Failed'), findsOneWidget);
    await device.tap('#LF-20270110-0042');
    expect(device.text('Read only · Contact details hidden'), findsOneWidget);
    await tester.tap(find.byType(BackButton));
    await tester.pumpAndSettle();
    expect(device.text('Recent activity'), findsOneWidget);

    // Reading the history sends no command.
    expect(commands(gateway), sent);
    const missions = '/api/drivers/me/missions/${fixtures.deliveryId}';
    const delivery = '/api/deliveries/${fixtures.deliveryId}';
    expect(sent, [
      for (var attempt = 1; attempt <= 2; attempt++) ...[
        '$missions/start-drop-off',
        '$delivery/drop-off/arrival',
        '/api/drivers/me/incidents',
      ],
      '$missions/start-return',
      '$delivery/return/arrival',
      '$delivery/return/confirmation',
    ]);
  });
}

/// The application of one driver. Two devices can be shown side by side.
class _Device {
  _Device(this._tester, String owner) : _key = Key(owner);

  final WidgetTester _tester;
  final Key _key;

  Widget show(SimulatedDriverGateway gateway) => SizedBox(
    key: _key,
    width: 400,
    child: MaterialApp(
      theme: AppTheme.light,
      home: DriverHomeScreen(
        repository: gateway.repository(),
        profileCard: const Text('Profile card'),
        refreshCount: 0,
        onRefresh: () {},
        onSignOut: () {},
        readPosition: () async => null,
      ),
    ),
  );

  Finder _own(Finder finder) =>
      find.descendant(of: find.byKey(_key), matching: finder);

  Finder text(String value) => _own(find.text(value));

  Finder textContaining(String value) => _own(find.textContaining(value));

  Future<void> tap(String label) async {
    final finder = text(label).last;
    await _tester.ensureVisible(finder);
    await _tester.tap(finder);
    await _tester.pumpAndSettle();
  }

  Future<void> choose(String field, String value) async {
    final finder = find.ancestor(
      of: text(field),
      matching: find.byType(InputDecorator),
    );
    await _tester.ensureVisible(finder.first);
    await _tester.tap(finder.first);
    await _tester.pumpAndSettle();
    await tap(value);
  }

  Future<void> wait(int seconds) async {
    await _tester.pump(Duration(seconds: seconds));
    await _tester.pumpAndSettle();
  }

  bool enabled(String label) =>
      _tester
          .widget<ButtonStyleButton>(
            find.ancestor(
              of: text(label),
              matching: find.bySubtype<ButtonStyleButton>(),
            ),
          )
          .onPressed !=
      null;
}
