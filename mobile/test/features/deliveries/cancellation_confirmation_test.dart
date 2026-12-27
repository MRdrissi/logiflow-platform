import 'dart:async';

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
import 'package:mobile/features/deliveries/presentation/screens/my_deliveries_screen.dart';
import 'package:mobile/features/deliveries/presentation/widgets/cancellation_confirmation_dialog.dart';

import 'v2_fixtures.dart' as v2;

class _Repository extends Fake implements DeliveryRepository {
  final commands = <CancelDelivery>[];
  final queries = <DeliveryQuery>[];
  int detailReads = 0;
  int historyReads = 0;
  bool cancelled = false;
  DeliveryException? failure;
  Completer<void>? gate;

  @override
  Future<DeliveryPage> list([
    DeliveryQuery query = const DeliveryQuery(),
  ]) async {
    queries.add(query);
    final visible = switch (query.tab) {
      DeliveryTab.all => true,
      DeliveryTab.history => cancelled,
      DeliveryTab.active => !cancelled,
    };
    return DeliveryPage.fromJson({
      ...v2.emptyPage,
      'size': query.size,
      if (visible) ...{
        'content': [cancelled ? v2.cancelled : v2.requested],
        'totalPages': 1,
        'totalElements': 1,
      },
    });
  }

  @override
  Future<Delivery> detail(String id) async {
    detailReads++;
    return Delivery.fromJson(cancelled ? v2.cancelled : v2.requested);
  }

  @override
  Future<DeliveryHistory> history(String id) async {
    historyReads++;
    return DeliveryHistory.fromJson({
      ...v2.history,
      if (!cancelled) 'events': [(v2.history['events'] as List).last],
    });
  }

  @override
  Future<Delivery> cancel(CancelDelivery command) async {
    commands.add(command);
    final pending = gate;
    if (pending != null) await pending.future;
    final error = failure;
    if (error != null) throw error;
    cancelled = true;
    return Delivery.fromJson(v2.cancelled);
  }
}

final _success = find.byType(CancellationSuccessScreen);
final _next = find.byKey(const ValueKey('cancellation-continue'));
final _comment = find.byKey(const ValueKey('cancellation-comment'));
final _dialog = find.byType(CancellationConfirmationDialog);
final _confirm = find.byKey(const ValueKey('confirm-cancellation'));

Future<void> _tap(WidgetTester tester, Finder target) async {
  await tester.ensureVisible(target);
  await tester.pumpAndSettle();
  await tester.tap(target);
  await tester.pumpAndSettle();
}

Future<void> _open(
  WidgetTester tester,
  _Repository repo, {
  bool fromDashboard = false,
}) async {
  await tester.pumpWidget(
    MaterialApp(
      theme: AppTheme.light,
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
  for (final label in [
    if (!fromDashboard) 'Deliveries',
    'LF-20270110-0042',
    'View delivery',
    'Cancel delivery',
  ]) {
    await _tap(tester, find.text(label));
  }
  expect(find.byType(CancelDeliveryScreen), findsOneWidget);
}

Future<void> _review(
  WidgetTester tester,
  _Repository repo, {
  bool fromDashboard = false,
}) async {
  await _open(tester, repo, fromDashboard: fromDashboard);
  await _tap(tester, find.text('Other'));
  await tester.enterText(_comment, v2.cancellation['comment'] as String);
  await tester.pumpAndSettle();
  await _tap(tester, _next);
  expect(_dialog, findsOneWidget);
  expect(repo.commands, isEmpty);
}

void main() {
  testWidgets('Continue requires a reason and a nonblank comment for Other', (
    tester,
  ) async {
    final repo = _Repository();
    await _open(tester, repo);
    expect(tester.widget<FilledButton>(_next).onPressed, isNull);
    await _tap(tester, find.text('Change of plans'));
    expect(tester.widget<FilledButton>(_next).onPressed, isNotNull);
    await _tap(tester, find.text('Other'));
    await tester.enterText(_comment, '  ');
    await tester.pumpAndSettle();
    expect(tester.widget<FilledButton>(_next).onPressed, isNull);
    await tester.enterText(_comment, 'Recipient unavailable');
    await tester.pumpAndSettle();
    expect(tester.widget<FilledButton>(_next).onPressed, isNotNull);
    expect(repo.commands, isEmpty);
  });

  testWidgets(
    'Review shows reference, reason and finality. Keep preserves the draft',
    (tester) async {
      final repo = _Repository();
      await _review(tester, repo);
      expect(
        find.text('Delivery LF-20270110-0042 will be cancelled.'),
        findsOneWidget,
      );
      expect(find.text('Reason: Other'), findsOneWidget);
      expect(find.text('This action cannot be undone.'), findsOneWidget);
      await _tap(
        tester,
        find.descendant(of: _dialog, matching: find.text('Keep delivery')),
      );
      expect(_dialog, findsNothing);
      expect(
        tester.widget<TextField>(_comment).controller!.text,
        v2.cancellation['comment'],
      );
      expect(tester.widget<FilledButton>(_next).onPressed, isNotNull);
      await _tap(tester, find.text('Keep delivery'));
      expect(find.byType(DeliveryDetailScreen), findsOneWidget);
      expect(repo.commands, isEmpty);
      expect(repo.detailReads, 1);
    },
  );

  testWidgets('Outside taps are ignored and Back dismisses only the dialog', (
    tester,
  ) async {
    final repo = _Repository();
    await _review(tester, repo);
    await tester.tapAt(const Offset(4, 4));
    await tester.pumpAndSettle();
    expect(_dialog, findsOneWidget);
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(_dialog, findsNothing);
    expect(find.byType(CancelDeliveryScreen), findsOneWidget);
    expect(tester.widget<FilledButton>(_next).onPressed, isNotNull);
    expect(repo.commands, isEmpty);
  });

  testWidgets(
    'Double tap sends one command and Back is blocked during submission',
    (tester) async {
      final gate = Completer<void>();
      final repo = _Repository()..gate = gate;
      await _review(tester, repo);
      await tester.tap(_confirm);
      await tester.tap(_confirm, warnIfMissed: false);
      await tester.pump();
      await tester.binding.handlePopRoute();
      await tester.pump(const Duration(milliseconds: 100));
      expect(_dialog, findsOneWidget);
      expect(repo.commands.single.toJson(), v2.cancellation);
      expect(repo.commands.single.deliveryId, v2.id);
      gate.complete();
      await tester.pumpAndSettle();
      expect(_success, findsOneWidget);
      expect(find.text('LF-20270110-0042'), findsOneWidget);
      expect(find.text('Cancellation reason'), findsOneWidget);
      expect(find.text('Other'), findsOneWidget);
      expect(find.text('Cancelled'), findsOneWidget);
      expect(
        find.byType(CancelDeliveryScreen, skipOffstage: false),
        findsNothing,
      );
      await _tap(tester, find.text('View delivery'));
      expect(repo.commands, hasLength(1));
      expect(find.byType(DeliveryDetailScreen), findsOneWidget);
      expect(find.text('Cancelled'), findsOneWidget);
      expect(find.text('Cancel delivery'), findsNothing);
    },
  );

  testWidgets(
    'Success reloads detail, history, list and both dashboard sections',
    (tester) async {
      final repo = _Repository();
      await _review(tester, repo);
      final before = repo.queries.length;
      await _tap(tester, _confirm);
      expect(_success, findsOneWidget);
      await _tap(tester, find.text('View delivery'));
      expect(repo.detailReads, 2);
      expect(repo.historyReads, 2);
      expect(
        repo.queries.skip(before).map((q) => q.tab),
        unorderedEquals([
          DeliveryTab.active,
          DeliveryTab.history,
          DeliveryTab.all,
        ]),
      );
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      expect(find.byType(MyDeliveriesScreen), findsOneWidget);
      expect(find.text('Cancelled'), findsOneWidget);
    },
  );

  testWidgets(
    'Back from success refreshes details without reopening the form',
    (tester) async {
      final repo = _Repository();
      await _review(tester, repo);
      await _tap(tester, _confirm);
      expect(_success, findsOneWidget);
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      expect(find.byType(DeliveryDetailScreen), findsOneWidget);
      expect(find.byType(CancelDeliveryScreen), findsNothing);
      expect(find.text('Cancelled'), findsOneWidget);
      expect(repo.detailReads, 2);
      expect(repo.historyReads, 2);
      expect(repo.commands, hasLength(1));
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      expect(find.byType(MyDeliveriesScreen), findsOneWidget);
    },
  );

  testWidgets(
    'My deliveries reuses the refreshed list without an extra detail request',
    (tester) async {
      final repo = _Repository();
      await _review(tester, repo);
      await _tap(tester, _confirm);
      await _tap(tester, find.text('My deliveries'));
      expect(find.byType(MyDeliveriesScreen), findsOneWidget);
      expect(find.text('Cancelled'), findsOneWidget);
      expect(
        find.byType(DeliveryDetailScreen, skipOffstage: false),
        findsNothing,
      );
      expect(repo.queries.where((q) => q.tab == DeliveryTab.all), hasLength(2));
      expect(repo.detailReads, 1);
      expect(repo.historyReads, 1);
      expect(repo.commands, hasLength(1));
    },
  );

  testWidgets(
    'From dashboard My deliveries opens All with the cancelled delivery',
    (tester) async {
      final repo = _Repository();
      await _review(tester, repo, fromDashboard: true);
      await _tap(tester, _confirm);
      await _tap(tester, find.text('My deliveries'));
      expect(find.byType(MyDeliveriesScreen), findsOneWidget);
      expect(find.text('LF-20270110-0042'), findsOneWidget);
      expect(find.text('Cancelled'), findsOneWidget);
      expect(repo.queries.where((q) => q.tab == DeliveryTab.all), hasLength(1));
      expect(repo.commands, hasLength(1));
    },
  );

  testWidgets(
    'A short success screen uses the server reason and keeps actions reachable',
    (tester) async {
      tester.view.physicalSize = const Size(320, 400);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);
      final delivery = Delivery.fromJson({
        ...v2.cancelled,
        'cancellation': {'reason': 'CHANGE_OF_PLANS', 'comment': null},
      });
      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.light,
          home: Builder(
            builder: (context) => Scaffold(
              body: TextButton(
                onPressed: () =>
                    Navigator.of(context).push<CancellationSuccessAction>(
                      MaterialPageRoute<CancellationSuccessAction>(
                        builder: (_) =>
                            CancellationSuccessScreen(delivery: delivery),
                      ),
                    ),
                child: const Text('Open'),
              ),
            ),
          ),
        ),
      );
      await _tap(tester, find.text('Open'));
      expect(find.text('Change of plans'), findsOneWidget);
      expect(find.text(delivery.reference), findsOneWidget);
      expect(find.text(delivery.id), findsNothing);
      await _tap(tester, find.text('My deliveries'));
      expect(find.text('Open'), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('A timeout offers a manual retry using the same command', (
    tester,
  ) async {
    final repo = _Repository()
      ..failure = const DeliveryException(DeliveryFailure.network);
    await _review(tester, repo);
    await _tap(tester, _confirm);
    expect(find.text('Retry cancellation'), findsOneWidget);
    expect(repo.commands, hasLength(1));
    repo.failure = null;
    await _tap(tester, find.text('Retry cancellation'));
    expect(repo.commands, hasLength(2));
    expect(repo.commands.last, same(repo.commands.first));
    expect(_success, findsOneWidget);
    expect(find.text('Cancelled'), findsOneWidget);
  });

  testWidgets('Check delivery after an uncertain response never resubmits', (
    tester,
  ) async {
    final repo = _Repository()
      ..failure = const DeliveryException(DeliveryFailure.network);
    await _review(tester, repo);
    await _tap(tester, _confirm);
    repo.cancelled = true;
    await _tap(tester, find.text('Check delivery'));
    expect(_success, findsNothing);
    expect(repo.commands, hasLength(1));
    expect(repo.detailReads, 2);
    expect(find.text('Cancelled'), findsOneWidget);
  });

  testWidgets('409 reloads the authoritative state without a second command', (
    tester,
  ) async {
    final repo = _Repository()
      ..failure = const DeliveryException(
        DeliveryFailure.versionConflict,
        statusCode: 409,
      );
    await _review(tester, repo);
    repo.cancelled = true;
    await _tap(tester, _confirm);
    expect(repo.commands, hasLength(1));
    expect(repo.detailReads, 2);
    expect(repo.historyReads, 2);
    expect(find.text('Cancelled'), findsOneWidget);
    expect(find.text('Cancel delivery'), findsNothing);
    expect(_success, findsNothing);
  });

  testWidgets(
    'Validation failure returns to the form and requires a correction',
    (tester) async {
      final repo = _Repository()
        ..failure = const DeliveryException(
          DeliveryFailure.validation,
          statusCode: 400,
        );
      await _review(tester, repo);
      await _tap(tester, _confirm);
      expect(_dialog, findsNothing);
      expect(
        find.text('Check the reason and details before continuing.'),
        findsOneWidget,
      );
      expect(tester.widget<FilledButton>(_next).onPressed, isNull);
      await tester.enterText(_comment, 'Updated reason');
      await tester.pumpAndSettle();
      expect(tester.widget<FilledButton>(_next).onPressed, isNotNull);
      expect(repo.commands, hasLength(1));
    },
  );
}
