import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_timeline.dart';

import 'v2_fixtures.dart' as v2;

List<DeliveryEvent> get _history => DeliveryHistory.fromJson(v2.history).events;

Future<void> _show(
  WidgetTester tester, {
  List<DeliveryEvent>? events,
  bool loading = false,
  bool hasError = false,
  Future<void> Function()? onRetry,
  double textScale = 1,
}) async {
  await tester.pumpWidget(
    MaterialApp(
      theme: AppTheme.light,
      home: Scaffold(
        body: Builder(
          builder: (context) => MediaQuery(
            data: MediaQuery.of(context)
                .copyWith(textScaler: TextScaler.linear(textScale)),
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(16),
              child: DeliveryTimeline(
                events: events ?? _history,
                loading: loading,
                hasError: hasError,
                onRetry: onRetry ?? () async {},
              ),
            ),
          ),
        ),
      ),
    ),
  );
}

Future<void> _toggle(WidgetTester tester) async {
  await tester.tap(find.text('Delivery timeline'));
  await tester.pump();
}

void main() {
  testWidgets('Shows assignment and reassignment in the timeline', (
    tester,
  ) async {
    await _show(
      tester,
      events: [
        for (final type in ['DeliveryReassigned', 'DeliveryAssigned'])
          DeliveryEvent.fromJson({'type': type, 'status': 'SCHEDULED'}),
        _history.last,
      ],
    );
    await _toggle(tester);
    expect(find.text('Scheduled'), findsOneWidget);
    expect(find.text('Reassigned'), findsOneWidget);
    expect(find.text('Cancelled'), findsNothing);
  });

  testWidgets('Shows an interruption without a new status', (tester) async {
    await _show(
      tester,
      events: [
        DeliveryEvent.fromJson({
          'type': 'DeliveryInterrupted',
          'status': 'IN_TRANSIT',
        }),
        _history.last,
      ],
    );
    await _toggle(tester);
    expect(find.text('Interrupted'), findsOneWidget);
    expect(
      find.text('Your driver had a problem. The delivery is on hold.'),
      findsOneWidget,
    );
  });

  for (final (name, fields, description) in [
    (
      'a late arrival',
      {'estimatedArrivalAt': DateTime(2027, 1, 11, 10, 38), 'delayMinutes': 8},
      'Expected at 10:38, 8 min late.',
    ),
    (
      'an arrival on time',
      {'estimatedArrivalAt': DateTime(2027, 1, 11, 10, 20), 'delayMinutes': 0},
      'Expected at 10:20.',
    ),
    ('no forecast', <String, Object>{}, 'The delivery is on its way again.'),
  ]) {
    testWidgets('Shows a resumption with $name', (tester) async {
      final arrival = fields['estimatedArrivalAt'] as DateTime?;
      await _show(
        tester,
        events: [
          DeliveryEvent.fromJson({
            'type': 'DeliveryResumed',
            'status': 'IN_TRANSIT',
            'occurredAt': DateTime(
              2027,
              1,
              11,
              10,
              11,
            ).toUtc().toIso8601String(),
            'estimatedArrivalAt': arrival?.toUtc().toIso8601String(),
            'delayMinutes': fields['delayMinutes'],
          }),
          _history.last,
        ],
      );
      await _toggle(tester);
      expect(find.text('Resumed'), findsOneWidget);
      expect(find.text(description), findsOneWidget);
    });
  }

  testWidgets('Shows the failed attempts of each operation', (tester) async {
    await _show(
      tester,
      events: [
        for (final (status, attempt) in [
          ('IN_TRANSIT', 1),
          ('PICKING_UP', 2),
          ('PICKING_UP', 1),
        ])
          DeliveryEvent.fromJson({
            'type': 'DeliveryAttemptFailed',
            'status': status,
            'attempt': attempt,
          }),
        _history.last,
      ],
    );
    await _toggle(tester);
    expect(find.text('Recipient unavailable'), findsOneWidget);
    expect(find.text('Sender unavailable'), findsNWidgets(2));
    expect(find.text('Attempt 1 of 2.'), findsNWidgets(2));
    expect(find.text('Attempt 2 of 2.'), findsOneWidget);
  });

  testWidgets('Shows the return of the parcel, then the failure', (
    tester,
  ) async {
    await _show(
      tester,
      events: [
        DeliveryEvent.fromJson({'type': 'DeliveryFailed', 'status': 'FAILED'}),
        for (final type in ['DeliveryReturned', 'DeliveryReturnReached'])
          DeliveryEvent.fromJson({'type': type, 'status': 'IN_TRANSIT'}),
        DeliveryEvent.fromJson({
          'type': 'DeliveryAttemptFailed',
          'status': 'IN_TRANSIT',
          'operation': 'RETURN',
          'attempt': 3,
        }),
        for (final type in ['DeliveryReturnStarted', 'DeliveryReturnRequired'])
          DeliveryEvent.fromJson({'type': type, 'status': 'IN_TRANSIT'}),
        _history.last,
      ],
    );
    await _toggle(tester);
    for (final label in [
      'Failed',
      'Returned',
      'At return point',
      'Return not completed',
      'Attempt 3.',
      'Returning',
      'Return planned',
    ]) {
      expect(find.text(label), findsOneWidget);
    }
    expect(DeliveryStatus.failed.isActive, isFalse);
    expect(DeliveryStatus.failed.hasDriver, isFalse);
  });

  testWidgets('Shows each step of the pickup and the drop-off', (tester) async {
    await _show(
      tester,
      events: [
        for (final type in [
          'DeliveryCompleted',
          'DeliveryRecipientVerified',
          'DeliveryDropOffReached',
          'DeliveryDropOffStarted',
        ])
          DeliveryEvent.fromJson({'type': type, 'status': 'IN_TRANSIT'}),
        DeliveryEvent.fromJson({
          'type': 'DeliveryCollected',
          'status': 'IN_TRANSIT',
        }),
        DeliveryEvent.fromJson({
          'type': 'DeliveryPickupReached',
          'status': 'PICKING_UP',
        }),
        DeliveryEvent.fromJson({
          'type': 'DeliveryPickupStarted',
          'status': 'PICKING_UP',
        }),
        _history.last,
      ],
    );
    await _toggle(tester);
    expect(find.text('Picking up'), findsOneWidget);
    expect(find.text('Driver on the way to pickup.'), findsOneWidget);
    expect(find.text('At pickup'), findsOneWidget);
    expect(find.text('Driver arrived at pickup.'), findsOneWidget);
    expect(find.text('In transit'), findsOneWidget);
    expect(find.text('Parcel collected.'), findsOneWidget);
    expect(find.text('Driver on the way to the recipient.'), findsOneWidget);
    expect(find.text('Driver arrived at drop-off.'), findsOneWidget);
    expect(find.text('Recipient code verified.'), findsOneWidget);
    expect(find.text('Parcel handed over.'), findsOneWidget);
  });

  testWidgets('Starts collapsed and toggles without another read', (
    tester,
  ) async {
    var retries = 0;
    await _show(
      tester,
      onRetry: () async {
        retries++;
      },
    );
    expect(find.text('Delivery timeline'), findsOneWidget);
    expect(find.text('Confirmed'), findsNothing);
    expect(find.text('Cancelled'), findsNothing);
    await _toggle(tester);
    expect(find.text('Confirmed'), findsOneWidget);
    await _toggle(tester);
    expect(find.text('Confirmed'), findsNothing);
    expect(find.text('Cancelled'), findsNothing);
    expect(retries, 0);
  });

  testWidgets('Cancelled stays readable with the latest event first', (
    tester,
  ) async {
    await _show(tester);
    await _toggle(tester);
    final cancelled = tester.getTopLeft(find.text('Cancelled')).dy;
    final confirmed = tester.getTopLeft(find.text('Confirmed')).dy;
    expect(cancelled, lessThan(confirmed));
    expect(find.text('Delivery request cancelled.'), findsOneWidget);
    expect(find.text('Delivery request created.'), findsOneWidget);
    expect(find.textContaining('DeliveryCancelled'), findsNothing);
    expect(find.textContaining('DeliveryCreated'), findsNothing);
  });

  testWidgets('Pending shows only the completed creation step', (tester) async {
    await _show(tester, events: [_history.last]);
    await _toggle(tester);
    expect(find.text('Confirmed'), findsOneWidget);
    for (final label in [
      'Scheduled',
      'Picking up',
      'In transit',
      'Delivered',
      'Cancelled',
    ]) {
      expect(find.text(label), findsNothing);
    }
  });

  testWidgets('Shows the date and time on the local clock', (tester) async {
    final local = DateTime(2027, 1, 12, 23, 47);
    final event = DeliveryEvent.fromJson({
      'type': 'DeliveryCreated',
      'occurredAt': local.toUtc().toIso8601String(),
    });
    await _show(tester, events: [event]);
    await _toggle(tester);
    final context = tester.element(find.byType(DeliveryTimeline));
    final date = MaterialLocalizations.of(context).formatShortDate(local);
    expect(find.text('$date · 23:47'), findsOneWidget);
  });

  testWidgets('A missing timestamp is never replaced by the current time', (
    tester,
  ) async {
    await _show(
      tester,
      events: [
        DeliveryEvent.fromJson({'type': 'DeliveryCreated'}),
      ],
    );
    await _toggle(tester);
    expect(find.text('Confirmed'), findsOneWidget);
    expect(find.text('Date and time unavailable'), findsOneWidget);
  });

  testWidgets('Unknown event names never appear in the public timeline', (
    tester,
  ) async {
    await _show(
      tester,
      events: [
        DeliveryEvent.fromJson({'type': 'InternalProjectionRebuilt'}),
        _history.last,
      ],
    );
    await _toggle(tester);
    expect(find.textContaining('InternalProjectionRebuilt'), findsNothing);
    expect(find.text('Confirmed'), findsOneWidget);
    expect(find.text('Cancelled'), findsNothing);
  });

  testWidgets('Empty history is distinct from an error', (tester) async {
    await _show(tester, events: const []);
    await _toggle(tester);
    expect(find.text('No delivery events available.'), findsOneWidget);
    expect(find.text('Retry'), findsNothing);
    expect(find.byType(LinearProgressIndicator), findsNothing);
  });

  testWidgets('Loading then success preserves the expanded card', (
    tester,
  ) async {
    await _show(tester, loading: true, events: const []);
    await _toggle(tester);
    expect(find.byType(LinearProgressIndicator), findsOneWidget);
    expect(find.text('No delivery events available.'), findsNothing);
    expect(find.text('Retry'), findsNothing);
    await _show(tester);
    expect(find.byType(LinearProgressIndicator), findsNothing);
    expect(find.text('Cancelled'), findsOneWidget);
  });

  testWidgets('Error hides stale rows and a double tap makes one retry', (
    tester,
  ) async {
    final pending = Completer<void>();
    var calls = 0;
    await _show(
      tester,
      hasError: true,
      onRetry: () {
        calls++;
        return pending.future;
      },
    );
    await _toggle(tester);
    expect(find.text('Could not load the delivery timeline.'), findsOneWidget);
    expect(find.text('Confirmed'), findsNothing);
    expect(calls, 0);
    await tester.tap(find.text('Retry'));
    await tester.tap(find.text('Retry'));
    await tester.pump();
    expect(calls, 1);
    expect(find.byType(LinearProgressIndicator), findsOneWidget);
    pending.complete();
    await tester.pump();
    await _show(tester);
    expect(find.text('Retry'), findsNothing);
    expect(find.text('Confirmed'), findsOneWidget);
  });

  testWidgets(
    'Large text wraps on a narrow screen and the last step is reachable',
    (tester) async {
      tester.view.devicePixelRatio = 1;
      tester.view.physicalSize = const Size(320, 340);
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);
      await _show(tester, textScale: 2);
      await _toggle(tester);
      final last = find.text('Delivery request created.');
      await tester.ensureVisible(last);
      await tester.pumpAndSettle();
      expect(last.hitTestable(), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );
}
