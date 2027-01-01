import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/client/presentation/screens/client_home_screen.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';
import 'package:mobile/features/deliveries/presentation/screens/cancel_delivery_screen.dart';
import 'package:mobile/features/deliveries/presentation/screens/cancellation_success_screen.dart';
import 'package:mobile/features/deliveries/presentation/screens/delivery_detail_screen.dart';

import 'v2_fixtures.dart' as v2;

class _Repository extends Fake implements DeliveryRepository {
  Delivery current = Delivery.fromJson({
    ...v2.requested,
    'price': {'amount': 42.05, 'currency': 'MAD'},
  });

  /// Status found by the server when it refuses the command.
  Delivery? changedTo;
  final commands = <CancelDelivery>[];
  int writes = 0;
  int details = 0;
  int histories = 0;

  @override
  Future<DeliveryPage> list([
    DeliveryQuery query = const DeliveryQuery(),
  ]) async {
    // The cached list can be older than the detail response.
    final page = query.tab == DeliveryTab.all ? v2.page : v2.emptyPage;
    return DeliveryPage.fromJson({...page, 'size': query.size});
  }

  @override
  Future<Delivery> detail(String id) async {
    details++;
    expect(id, v2.id);
    return current;
  }

  @override
  Future<DeliveryHistory> history(String id) async {
    histories++;
    expect(id, v2.id);
    if (current.status == DeliveryStatus.cancelled) {
      return DeliveryHistory.fromJson(v2.history);
    }
    return DeliveryHistory.fromJson({
      'deliveryId': id,
      'events': [
        if (current.status == DeliveryStatus.pickingUp)
          {
            'type': 'DeliveryPickupStarted',
            'status': 'PICKING_UP',
            'version': 3,
          },
        if (current.status.hasDriver)
          {'type': 'DeliveryAssigned', 'status': 'SCHEDULED', 'version': 2},
        (v2.history['events'] as List).last,
      ],
    });
  }

  @override
  Future<Delivery> cancel(CancelDelivery command) async {
    writes++;
    commands.add(command);
    final changed = changedTo;
    if (changed != null) {
      current = changed;
      changedTo = null;
      throw const DeliveryException(
        DeliveryFailure.versionConflict,
        code: 'VERSION_CONFLICT',
        statusCode: 409,
      );
    }
    return current = Delivery.fromJson({
      ...v2.cancelled,
      'version': command.expectedVersion + 1,
    });
  }
}

Future<void> _tap(WidgetTester tester, String text) async {
  final target = find.text(text);
  await tester.ensureVisible(target);
  await tester.pumpAndSettle();
  await tester.tap(target);
  await tester.pumpAndSettle();
}

Future<void> _openDetail(WidgetTester tester, _Repository repository) async {
  await tester.pumpWidget(
    MaterialApp(
      theme: AppTheme.light,
      home: ClientHomeScreen(
        deliveries: repository,
        profileCard: const SizedBox.shrink(),
        refreshCount: 0,
        onRefresh: () {},
        onSignOut: () {},
      ),
    ),
  );
  await tester.pumpAndSettle();
  await _tap(tester, 'Deliveries');
  await _tap(tester, 'LF-20270110-0042');
  await _tap(tester, 'View delivery');
  expect(find.byType(DeliveryDetailScreen), findsOneWidget);
}

Future<void> _confirm(WidgetTester tester) async {
  await _tap(tester, 'Cancel delivery');
  await _tap(tester, 'Change of plans');
  await _tap(tester, 'Continue');
  await _tap(tester, 'Confirm cancellation');
}

void main() {
  testWidgets('Scheduled is cancelled with its current version', (
    tester,
  ) async {
    final repository = _Repository()..current = Delivery.fromJson(v2.scheduled);
    await _openDetail(tester, repository);
    await _confirm(tester);
    expect(repository.commands.single.expectedVersion, 2);
    expect(find.byType(CancellationSuccessScreen), findsOneWidget);
  });

  testWidgets('A departure refuses the cancellation and shows Picking up', (
    tester,
  ) async {
    final repository = _Repository()
      ..current = Delivery.fromJson(v2.scheduled)
      ..changedTo = Delivery.fromJson(v2.pickingUp);
    await _openDetail(tester, repository);
    await _confirm(tester);
    expect(find.byType(DeliveryDetailScreen), findsOneWidget);
    expect(find.byType(CancellationSuccessScreen), findsNothing);
    expect(find.text('Picking up'), findsOneWidget);
    expect(find.textContaining('can no longer be cancelled'), findsOneWidget);
    expect(find.textContaining('Reloading'), findsNothing);
    expect(find.text('Cancel delivery'), findsNothing);
    expect(find.byTooltip('Contact driver'), findsOneWidget);
    expect(repository.writes, 1);
  });

  testWidgets('An assignment during the form allows a second attempt', (
    tester,
  ) async {
    final repository = _Repository()
      ..changedTo = Delivery.fromJson(v2.scheduled);
    await _openDetail(tester, repository);
    await _confirm(tester);
    // The badge and the step of the progress.
    expect(find.text('Scheduled'), findsNWidgets(2));
    expect(find.textContaining('can no longer be cancelled'), findsNothing);
    expect(repository.writes, 1);
    // The message must not cover the action.
    await tester.pump(const Duration(seconds: 5));
    await tester.pumpAndSettle();
    await _confirm(tester);
    expect(repository.commands.map((c) => c.expectedVersion), [1, 2]);
    expect(find.byType(CancellationSuccessScreen), findsOneWidget);
  });

  testWidgets(
    'Pending opens CLI-07 with the verified detail, then Keep returns without writing',
    (tester) async {
      final repository = _Repository();
      await _openDetail(tester, repository);
      await _tap(tester, 'Cancel delivery');
      final form = tester.widget<CancelDeliveryScreen>(
        find.byType(CancelDeliveryScreen),
      );
      expect(form.delivery, same(repository.current));
      expect(find.text('42.05 MAD'), findsOneWidget);
      expect(find.text('LF-20270110-0042'), findsOneWidget);
      expect(find.text('Why are you cancelling?'), findsOneWidget);
      expect(repository.writes, 0);
      await _tap(tester, 'Keep delivery');
      expect(find.byType(DeliveryDetailScreen), findsOneWidget);
      expect(find.byType(CancelDeliveryScreen), findsNothing);
      expect(find.text('Pending'), findsOneWidget);
      expect(repository.details, 1);
      expect(repository.histories, 1);
      expect(repository.writes, 0);
    },
  );

  testWidgets(
    'A stale Pending card cannot reopen cancellation after a status change',
    (tester) async {
      final repository = _Repository()
        ..current = Delivery.fromJson(v2.cancelled);
      await _openDetail(tester, repository);
      expect(find.text('Cancelled'), findsOneWidget);
      expect(find.text('Cancel delivery'), findsNothing);
      expect(find.text('Delivery timeline'), findsOneWidget);
      expect(repository.writes, 0);
    },
  );

  testWidgets('A missing version prevents opening CLI-07', (tester) async {
    final repository = _Repository()
      ..current = Delivery.fromJson({...v2.requested, 'version': null});
    await _openDetail(tester, repository);
    expect(find.text('Pending'), findsOneWidget);
    expect(find.text('Cancel delivery'), findsNothing);
    expect(repository.writes, 0);
  });

  testWidgets('Double tap opens one form and system Back returns to details', (
    tester,
  ) async {
    final repository = _Repository();
    await _openDetail(tester, repository);
    final button = find.text('Cancel delivery');
    await tester.tap(button);
    await tester.tap(button, warnIfMissed: false);
    await tester.pumpAndSettle();
    expect(find.byType(CancelDeliveryScreen), findsOneWidget);
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(find.byType(DeliveryDetailScreen), findsOneWidget);
    expect(repository.writes, 0);
  });

  testWidgets(
    'Other requires a nonblank comment and changing reason keeps the draft',
    (tester) async {
      final repository = _Repository();
      await _openDetail(tester, repository);
      await _tap(tester, 'Cancel delivery');
      await _tap(tester, 'Other');
      final comment = find.byKey(const ValueKey('cancellation-comment'));
      await tester.enterText(comment, '   ');
      await tester.pumpAndSettle();
      expect(find.text('Please describe your reason.'), findsOneWidget);
      await tester.enterText(comment, 'Recipient unavailable');
      await tester.pumpAndSettle();
      expect(find.text('Please describe your reason.'), findsNothing);
      await _tap(tester, 'Change of plans');
      final tiles = tester.widgetList<RadioListTile<CancellationReason>>(
        find.byType(RadioListTile<CancellationReason>),
      );
      expect(
        tiles.where((tile) => tile.selected).single.value,
        CancellationReason.changeOfPlans,
      );
      expect(
        tester.widget<TextField>(comment).controller!.text,
        'Recipient unavailable',
      );
      await _tap(tester, 'Keep delivery');
      expect(repository.writes, 0);
    },
  );
}
