import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';
import 'package:mobile/features/deliveries/presentation/delivery_dashboard_controller.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_dashboard.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_list_card.dart';

import 'v2_fixtures.dart' as v2;

class _Repository extends Fake implements DeliveryRepository {
  final calls = <DeliveryTab>[];
  final failures = <DeliveryTab, DeliveryFailure>{};
  List<int> active = [8, 7];
  List<int> historyIds = [3];
  Completer<void>? gate;

  @override
  Future<DeliveryPage> list([
    DeliveryQuery query = const DeliveryQuery(),
  ]) async {
    calls.add(query.tab);
    final wait = gate;
    if (wait != null) await wait.future;
    final failure = failures[query.tab];
    if (failure != null) throw DeliveryException(failure);
    final past = query.tab == DeliveryTab.history;
    final ids = past ? historyIds : active;
    return DeliveryPage.fromJson({
      'page': 0,
      'size': query.size,
      'totalElements': ids.length,
      'totalPages': (ids.length + query.size - 1) ~/ query.size,
      'content': [
        for (final id in ids.take(query.size))
          {
            ...(past ? v2.cancelled : v2.requested),
            'id': 'a18a512b-7f91-44ac-8f07-${id.toString().padLeft(12, '0')}',
            'reference': 'LF-$id',
          },
      ],
    });
  }
}

void main() {
  late _Repository repo;
  late DeliveryDashboardController dashboard;
  late List<DeliveryTab> tabs;
  late List<Delivery> opened;
  late int creations;

  setUp(() {
    repo = _Repository();
    dashboard = DeliveryDashboardController(repo);
    addTearDown(dashboard.dispose);
    tabs = [];
    opened = [];
    creations = 0;
  });

  Future<void> show(
    WidgetTester tester, {
    double scale = 1,
    Size size = const Size(390, 844),
    Future<void> Function(Delivery)? onView,
    bool load = true,
  }) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = size;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    if (load) await dashboard.refresh();
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        home: Scaffold(
          body: MediaQuery(
            data: MediaQueryData(
              size: size,
              textScaler: TextScaler.linear(scale),
            ),
            child: DeliveryDashboard(
              controller: dashboard,
              onCreateDelivery: () async {
                creations++;
              },
              onViewAll: tabs.add,
              onViewDelivery:
                  onView ?? (delivery) async => opened.add(delivery),
            ),
          ),
        ),
      ),
    );
    if (load) await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, Finder target) async {
    await tester.ensureVisible(target);
    await tester.pumpAndSettle();
    await tester.tap(target);
    await tester.pumpAndSettle();
  }

  testWidgets('Shows the two active rows and the latest history row', (
    tester,
  ) async {
    repo.active = [8, 7, 6];
    repo.historyIds = [3, 2];
    await show(tester);
    expect(find.byType(DeliveryListCard), findsNWidgets(3));
    expect(find.text('LF-8'), findsOneWidget);
    expect(find.text('LF-7'), findsOneWidget);
    expect(find.text('LF-3'), findsOneWidget);
    expect(find.text('LF-6'), findsNothing);
    expect(find.text('LF-2'), findsNothing);
    expect(find.text('Pending'), findsNWidgets(2));
    expect(find.text('Cancelled'), findsOneWidget);
    expect(repo.calls, hasLength(2));
  });

  testWidgets('Creation remains available when both sections are empty', (
    tester,
  ) async {
    repo.active = [];
    repo.historyIds = [];
    await show(tester);
    expect(find.text('No active deliveries'), findsOneWidget);
    expect(find.text('No past deliveries'), findsOneWidget);
    await tap(tester, find.text('Create delivery'));
    expect(creations, 1);
    expect(repo.calls, hasLength(2));
  });

  testWidgets('Loading does not briefly present empty results', (tester) async {
    final gate = Completer<void>();
    repo.gate = gate;
    final pending = dashboard.refresh();
    await show(tester, load: false);
    expect(find.byType(LinearProgressIndicator), findsNWidgets(2));
    expect(find.text('No active deliveries'), findsNothing);
    expect(find.text('Create delivery'), findsOneWidget);
    gate.complete();
    await pending;
    await tester.pumpAndSettle();
    expect(find.byType(LinearProgressIndicator), findsNothing);
    expect(find.text('LF-8'), findsOneWidget);
  });

  testWidgets('View all identifies the correct tab without reloading', (
    tester,
  ) async {
    await show(tester);
    expect(find.text('View all'), findsNWidgets(2));
    await tap(tester, find.byKey(const ValueKey(DeliveryTab.active)));
    await tap(tester, find.byKey(const ValueKey(DeliveryTab.history)));
    expect(tabs, [DeliveryTab.active, DeliveryTab.history]);
    expect(repo.calls, hasLength(2));
  });

  testWidgets('Expansion is exclusive across sections and reveals the route', (
    tester,
  ) async {
    await show(tester);
    await tap(tester, find.text('LF-8'));
    expect(find.text('Avenue Mohammed V, Rabat'), findsOneWidget);
    expect(find.text('Avenue Hassan II, Salé'), findsOneWidget);
    expect(find.textContaining('± 15 min'), findsNWidgets(4));
    await tap(tester, find.text('LF-3'));
    expect(find.text('View delivery'), findsOneWidget);
    expect(opened, isEmpty);
    await tap(tester, find.text('View delivery'));
    expect(opened.single.reference, 'LF-3');
    expect(opened.single.status, DeliveryStatus.cancelled);
    await tap(tester, find.text('LF-3'));
    expect(find.text('View delivery'), findsNothing);
  });

  testWidgets('Two taps cannot open two detail routes', (tester) async {
    final gate = Completer<void>();
    await show(
      tester,
      onView: (delivery) {
        opened.add(delivery);
        return gate.future;
      },
    );
    await tap(tester, find.text('LF-8'));
    final view = find.text('View delivery');
    await tester.ensureVisible(view);
    await tester.pumpAndSettle();
    await tester.tap(view);
    await tester.tap(view);
    await tester.pump();
    expect(opened.single.reference, 'LF-8');
    gate.complete();
    await tester.pumpAndSettle();
    await tap(tester, view);
    expect(opened, hasLength(2));
  });

  testWidgets('A partial failure keeps creation and retries only history', (
    tester,
  ) async {
    repo.failures[DeliveryTab.history] = DeliveryFailure.network;
    await show(tester);
    expect(find.text('Could not load recent deliveries.'), findsOneWidget);
    expect(find.text('LF-8'), findsOneWidget);
    expect(find.text('No past deliveries'), findsNothing);
    await tap(tester, find.text('Create delivery'));
    expect(creations, 1);
    repo.failures.clear();
    await tap(tester, find.text('Retry'));
    expect(repo.calls, [
      DeliveryTab.active,
      DeliveryTab.history,
      DeliveryTab.history,
    ]);
    expect(find.text('LF-3'), findsOneWidget);
    expect(find.text('Retry'), findsNothing);
  });

  testWidgets('Refresh replaces the previous contents without extra reads', (
    tester,
  ) async {
    await show(tester);
    repo.active = [9];
    repo.historyIds = [];
    await tap(tester, find.byTooltip('Refresh deliveries'));
    expect(find.text('LF-9'), findsOneWidget);
    expect(find.text('LF-8'), findsNothing);
    expect(find.text('No past deliveries'), findsOneWidget);
    expect(repo.calls, hasLength(4));
  });

  testWidgets('Access loss hides cached cards and presents one retry', (
    tester,
  ) async {
    await show(tester);
    repo.failures[DeliveryTab.active] = DeliveryFailure.forbidden;
    await tap(tester, find.byTooltip('Refresh deliveries'));
    expect(find.byType(DeliveryListCard), findsNothing);
    expect(find.text('You cannot access these deliveries.'), findsOneWidget);
    expect(find.text('Retry'), findsOneWidget);
    repo.failures.clear();
    await tap(tester, find.text('Retry'));
    expect(find.byType(DeliveryListCard), findsNWidgets(3));
  });

  testWidgets('Large text on a narrow screen keeps both sections reachable', (
    tester,
  ) async {
    await show(tester, size: const Size(320, 520), scale: 1.6);
    await tap(tester, find.text('Create delivery'));
    await tap(tester, find.text('LF-3'));
    await tap(tester, find.text('View delivery'));
    expect(creations, 1);
    expect(opened.single.reference, 'LF-3');
    expect(tester.takeException(), isNull);
  });
}
