import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_confirmed_dialog.dart';

import 'v2_fixtures.dart' as v2;

void main() {
  final delivery = Delivery.fromJson({
    ...v2.requested,
    'reference': 'LF-20270111-0987',
  });
  late List<DeliveryConfirmedAction> actions;

  Future<void> open(
    WidgetTester tester, {
    Size size = const Size(320, 568),
    double scale = 1,
  }) async {
    actions = [];
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = size;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        builder: (context, child) => MediaQuery(
          data: MediaQuery.of(context)
              .copyWith(textScaler: TextScaler.linear(scale)),
          child: child!,
        ),
        home: Builder(
          builder: (context) => Scaffold(
            body: Center(
              child: TextButton(
                onPressed: () async {
                  final result = await DeliveryConfirmedDialog.show(
                    context,
                    delivery: delivery,
                  );
                  actions.add(result);
                },
                child: const Text('Home'),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Home'));
    await tester.pumpAndSettle();
    expect(find.text('Delivery confirmed!'), findsOneWidget);
    expect(actions, isEmpty);
  }

  testWidgets('Displays the returned reference once and ignores outside taps', (
    tester,
  ) async {
    await open(tester);
    expect(find.text(delivery.reference), findsOneWidget);
    expect(find.text(delivery.id), findsNothing);
    expect(find.text('View delivery'), findsOneWidget);
    expect(find.text('Back to home'), findsOneWidget);
    await tester.tapAt(const Offset(4, 4));
    await tester.pumpAndSettle();
    expect(find.byType(DeliveryConfirmedDialog), findsOneWidget);
    expect(actions, isEmpty);
  });

  testWidgets('A double tap returns View delivery once and keeps Home', (
    tester,
  ) async {
    await open(tester);
    final button = find.text('View delivery');
    await tester.ensureVisible(button);
    final position = tester.getCenter(button);
    await tester.tap(button);
    await tester.tapAt(position);
    await tester.pumpAndSettle();
    expect(actions, [DeliveryConfirmedAction.viewDelivery]);
    expect(find.byType(DeliveryConfirmedDialog), findsNothing);
    expect(find.text('Home'), findsOneWidget);
  });

  testWidgets('Back to home is reachable on a short screen with large text', (
    tester,
  ) async {
    await open(tester, size: const Size(320, 400), scale: 1.5);
    final button = find.text('Back to home');
    await tester.ensureVisible(button);
    await tester.pumpAndSettle();
    await tester.tap(button);
    await tester.pumpAndSettle();
    expect(actions, [DeliveryConfirmedAction.home]);
    expect(find.text('Home'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('System Back returns home without opening details', (
    tester,
  ) async {
    await open(tester);
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(actions, [DeliveryConfirmedAction.home]);
    expect(find.byType(DeliveryConfirmedDialog), findsNothing);
    expect(find.text('Home'), findsOneWidget);
  });
}
