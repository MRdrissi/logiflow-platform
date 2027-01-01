import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/presentation/screens/delivery_detail_screen.dart';

import 'v2_fixtures.dart' as v2;

const _reference = 'LF-20270110-0042';

class _Repository extends Fake implements DeliveryRepository {
  final reads = <String>[];
  Delivery current = Delivery.fromJson(v2.requested);
  DeliveryFailure? detailFailure;
  DeliveryFailure? historyFailure;
  Completer<Delivery>? pending;
  bool inconsistent = false;

  @override
  Future<Delivery> detail(String id) async {
    reads.add(id);
    final failure = detailFailure;
    if (failure != null) {
      throw DeliveryException(failure, code: 'PRIVATE_ERROR');
    }
    if (pending != null) return pending!.future;
    return current;
  }

  @override
  Future<DeliveryHistory> history(String id) async {
    reads.add('$id/history');
    final failure = historyFailure;
    if (failure != null) {
      throw DeliveryException(failure, code: 'PRIVATE_ERROR');
    }
    if (current.status == DeliveryStatus.cancelled) {
      return DeliveryHistory.fromJson(v2.history);
    }
    return DeliveryHistory.fromJson({
      'deliveryId': id,
      'events': [
        if (inconsistent)
          {'type': 'DeliveryCancelled', 'status': 'CANCELLED', 'version': 1}
        else ...[
          if (current.status == DeliveryStatus.scheduled)
            {'type': 'DeliveryAssigned', 'status': 'SCHEDULED', 'version': 2},
          (v2.history['events'] as List).last,
        ],
      ],
    });
  }
}

Future<void> _open(
  WidgetTester tester,
  _Repository repository, {
  Future<bool> Function(Delivery)? onCancel,
  double scale = 1,
}) async {
  await tester.pumpWidget(
    MaterialApp(
      theme: AppTheme.light,
      builder: (context, child) => MediaQuery(
        data: MediaQuery.of(context)
            .copyWith(textScaler: TextScaler.linear(scale)),
        child: child!,
      ),
      home: DeliveryDetailScreen(
        deliveryId: v2.id,
        deliveries: repository,
        onCancel: onCancel,
      ),
    ),
  );
  if (repository.pending == null) await tester.pumpAndSettle();
}

Future<void> _tap(WidgetTester tester, String text) async {
  final target = find.text(text);
  await tester.ensureVisible(target);
  await tester.pumpAndSettle();
  await tester.tap(target);
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('The first load does not display unverified data', (
    tester,
  ) async {
    final gate = Completer<Delivery>();
    final repository = _Repository()..pending = gate;
    await _open(tester, repository);
    expect(find.byType(CircularProgressIndicator), findsOneWidget);
    expect(find.text(_reference), findsNothing);
    expect(repository.reads, [v2.id]);
    gate.complete(repository.current);
    await tester.pumpAndSettle();
    expect(find.text(_reference), findsOneWidget);
    expect(repository.reads, [v2.id, '${v2.id}/history']);
  });

  testWidgets('Pending shows the server reference, MAD, route and parcel', (
    tester,
  ) async {
    final repository = _Repository()
      ..current = Delivery.fromJson({
        ...v2.requested,
        'price': {'amount': 35.05, 'currency': 'MAD'},
      });
    await _open(tester, repository);
    for (final text in [
      _reference,
      'Pending',
      '35.05 MAD',
      'Avenue Mohammed V, Rabat',
      'Avenue Hassan II, Salé',
      'Sender: Amal Test',
      '+212600000001',
      'Instructions: Call before arrival',
      'Documents · 0.5 kg',
      '32 × 24 × 2 cm · Not fragile',
    ]) {
      expect(find.text(text), findsOneWidget, reason: text);
    }
    expect(find.textContaining('Track delivery'), findsNothing);
    expect(find.byTooltip('Contact driver'), findsNothing);
    expect(find.text('Not assigned yet'), findsOneWidget);
    expect(find.textContaining(v2.id), findsNothing);
    expect(find.text('Signed documents'), findsNothing);
    await _tap(tester, 'Package information');
    expect(find.text('Signed documents'), findsOneWidget);
    await _tap(tester, 'Drop-off information');
    expect(find.text('Recipient: Sami Test'), findsOneWidget);
    expect(find.text('+212600000002'), findsOneWidget);
    await _tap(tester, 'Pickup information');
    expect(find.text('Sender: Amal Test'), findsNothing);
    expect(repository.reads, hasLength(2));
  });

  testWidgets('Scheduled allows contact and cancellation, never tracking', (
    tester,
  ) async {
    final repository = _Repository()..current = Delivery.fromJson(v2.scheduled);
    await _open(tester, repository, onCancel: (_) async => true);
    // The badge and the step of the progress.
    expect(find.text('Scheduled'), findsNWidgets(2));
    expect(find.text('Youssef A.'), findsOneWidget);
    expect(find.byTooltip('Contact driver'), findsOneWidget);
    expect(find.text('Cancel delivery'), findsOneWidget);
    expect(find.textContaining('Track delivery'), findsNothing);
    await _tap(tester, 'Delivery timeline');
    expect(find.text('Driver assigned.'), findsOneWidget);
    expect(find.text('Delivery request created.'), findsOneWidget);
  });

  testWidgets('A pickup crossing midnight shows both local dates', (
    tester,
  ) async {
    final start = DateTime(2027, 1, 18, 23, 45);
    final end = start.add(const Duration(minutes: 30));
    final repository = _Repository()
      ..current = Delivery.fromJson({
        ...v2.requested,
        'pickup': {
          'timeWindow': {
            'startAt': start.toUtc().toIso8601String(),
            'endAt': end.toUtc().toIso8601String(),
          },
        },
      });
    await _open(tester, repository);
    final context = tester.element(find.byType(DeliveryDetailScreen));
    final local = MaterialLocalizations.of(context);
    expect(
      find.text(
        '${local.formatShortDate(start)} · 23:45 – ${local.formatShortDate(end)} · 00:15',
      ),
      findsOneWidget,
    );
  });

  testWidgets('Cancelled is readable with the newest step first', (
    tester,
  ) async {
    final repository = _Repository()..current = Delivery.fromJson(v2.cancelled);
    await _open(tester, repository, onCancel: (_) async => true);
    expect(find.text('Cancelled'), findsOneWidget);
    expect(find.text('Assigned driver'), findsNothing);
    expect(find.text('Reason: Other'), findsOneWidget);
    expect(find.text('The recipient is unavailable.'), findsOneWidget);
    expect(find.text('Cancel delivery'), findsNothing);
    await _tap(tester, 'Delivery timeline');
    final cancelled = tester.getTopLeft(
      find.text('Delivery request cancelled.'),
    );
    final created = tester.getTopLeft(find.text('Delivery request created.'));
    expect(cancelled.dy, lessThan(created.dy));
    expect(repository.reads, hasLength(2));
  });

  testWidgets(
    'Missing price, contact, parcel or version never become defaults',
    (tester) async {
      final repository = _Repository()
        ..current = Delivery.fromJson({
          'id': v2.id,
          'reference': _reference,
          'status': 'REQUESTED',
        });
      await _open(tester, repository, onCancel: (_) async => true);
      expect(find.text(_reference), findsOneWidget);
      expect(find.text('Not available'), findsWidgets);
      expect(find.textContaining('MAD'), findsNothing);
      expect(find.text('Cancel delivery'), findsNothing);
      expect(find.textContaining('null'), findsNothing);
      expect(find.textContaining('Amal'), findsNothing);
    },
  );

  for (final entry in {
    DeliveryFailure.unauthorized: 'Please sign in again.',
    DeliveryFailure.forbidden: 'You cannot access this delivery.',
    DeliveryFailure.notFound: 'Delivery not found.',
  }.entries) {
    testWidgets('${entry.key} stops before reading history', (tester) async {
      final repository = _Repository()..detailFailure = entry.key;
      await _open(tester, repository);
      expect(find.text(entry.value), findsOneWidget);
      expect(find.text(_reference), findsNothing);
      expect(find.text('Retry'), findsNothing);
      expect(find.textContaining('PRIVATE_ERROR'), findsNothing);
      expect(repository.reads, [v2.id]);
    });
  }

  testWidgets(
    'Retry after a detail failure reloads the resource and timeline',
    (tester) async {
      final repository = _Repository()..detailFailure = DeliveryFailure.network;
      await _open(tester, repository);
      expect(find.textContaining('PRIVATE_ERROR'), findsNothing);
      repository.detailFailure = null;
      await _tap(tester, 'Retry');
      expect(repository.reads, [v2.id, v2.id, '${v2.id}/history']);
      expect(find.text(_reference), findsOneWidget);
    },
  );

  testWidgets('History retry keeps the detail and requests only history', (
    tester,
  ) async {
    final repository = _Repository()..historyFailure = DeliveryFailure.network;
    await _open(tester, repository);
    expect(find.text(_reference), findsOneWidget);
    await _tap(tester, 'Delivery timeline');
    expect(find.text('Could not load the delivery timeline.'), findsOneWidget);
    repository.historyFailure = null;
    await _tap(tester, 'Retry');
    expect(repository.reads, [v2.id, '${v2.id}/history', '${v2.id}/history']);
    expect(find.text('Delivery request created.'), findsOneWidget);
  });

  testWidgets('A denied history refresh clears all delivery data', (
    tester,
  ) async {
    final repository = _Repository();
    await _open(tester, repository, onCancel: (_) async => true);
    expect(find.text(_reference), findsOneWidget);
    repository.historyFailure = DeliveryFailure.forbidden;
    await tester.tap(find.byTooltip('Refresh delivery'));
    await tester.pumpAndSettle();
    expect(find.text('You cannot access this delivery.'), findsOneWidget);
    expect(find.text(_reference), findsNothing);
    expect(find.text('Sender: Amal Test'), findsNothing);
    expect(find.text('Cancel delivery'), findsNothing);
    expect(find.text('Delivery timeline'), findsNothing);
  });

  testWidgets(
    'A mismatched history disables cancellation until both reads agree',
    (tester) async {
      final repository = _Repository()..inconsistent = true;
      await _open(tester, repository, onCancel: (_) async => true);
      expect(find.text('Cancel delivery'), findsNothing);
      await _tap(tester, 'Delivery timeline');
      repository.inconsistent = false;
      await _tap(tester, 'Retry');
      expect(repository.reads, [
        v2.id,
        '${v2.id}/history',
        v2.id,
        '${v2.id}/history',
      ]);
      expect(find.text('Cancel delivery'), findsOneWidget);
    },
  );

  testWidgets('CLI-07 receives the current version and can request a refresh', (
    tester,
  ) async {
    final repository = _Repository();
    final selected = <Delivery>[];
    await _open(
      tester,
      repository,
      onCancel: (delivery) async {
        selected.add(delivery);
        repository.current = Delivery.fromJson(v2.cancelled);
        return true;
      },
    );
    await tester.tap(find.text('Cancel delivery'));
    await tester.pumpAndSettle();
    expect(selected.single.id, v2.id);
    expect(selected.single.version, 1);
    expect(find.text('Cancelled'), findsOneWidget);
    expect(find.text('Cancel delivery'), findsNothing);
    expect(repository.reads, hasLength(4));
  });

  testWidgets(
    'A short narrow viewport can scroll to the timeline with large text',
    (tester) async {
      tester.view.devicePixelRatio = 1;
      tester.view.physicalSize = const Size(320, 420);
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);
      await _open(tester, _Repository(), scale: 2);
      await _tap(tester, 'Delivery timeline');
      final event = find.text('Delivery request created.');
      await tester.ensureVisible(event);
      await tester.pumpAndSettle();
      expect(event.hitTestable(), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );
}
