import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/theme/app_theme.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_review_cards.dart';

import 'v2_fixtures.dart' as v2;

void main() {
  final draft = DeliveryDraft.fromJson(v2.draft);
  final quote = DeliveryQuote.fromJson(draft, {
    ...v2.quote,
    'price': {'amount': 46.5, 'currency': 'MAD'},
  });

  Future<void> show(
      WidgetTester tester, {
        ValueChanged<ReviewSection>? onEdit,
      }) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(360, 640);
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.light,
        home: Scaffold(
          body: SingleChildScrollView(
            padding: const EdgeInsets.all(16),
            child: DeliveryReviewCards(quote: quote, onEdit: onEdit),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  testWidgets('Shows quoted data and exact MAD price on a narrow screen', (
      tester,
      ) async {
    await show(tester);
    expect(find.text('Avenue Mohammed V, Rabat'), findsOneWidget);
    expect(find.text('Amal Test'), findsOneWidget);
    expect(find.text('+212600000001'), findsOneWidget);
    expect(find.text('Instructions: Call before arrival'), findsOneWidget);
    expect(find.textContaining('± 15 min'), findsNWidgets(2));
    expect(find.text('Avenue Hassan II, Salé'), findsOneWidget);
    expect(find.text('Documents · 0.5 kg'), findsOneWidget);
    expect(find.text('32 × 24 × 2 cm · Not fragile'), findsOneWidget);
    final price = find.text('46.50 MAD');
    await tester.ensureVisible(price);
    expect(price.hitTestable(), findsOneWidget);
    expect(find.text('6.4 km · 24 min'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('Edit identifies the correct form step', (tester) async {
    final edits = <ReviewSection>[];
    await show(tester, onEdit: edits.add);
    for (final section in ['pickup', 'drop-off', 'package']) {
      await tap(tester, find.byKey(ValueKey('edit-$section')));
    }
    expect(edits, ReviewSection.values);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'Expands details and disables edits when no callback is supplied',
        (tester) async {
      await show(tester);
      expect(find.text('Sami Test'), findsNothing);
      await tap(tester, find.byTooltip('Expand drop-off'));
      expect(find.text('Sami Test'), findsOneWidget);
      expect(find.text('Instructions: None'), findsOneWidget);
      await tap(tester, find.byTooltip('Collapse drop-off'));
      expect(find.text('Sami Test'), findsNothing);
      await tap(tester, find.byTooltip('Expand package'));
      expect(find.text('Signed documents'), findsOneWidget);
      for (final section in ['pickup', 'drop-off', 'package']) {
        final edit = tester.widget<TextButton>(
          find.byKey(ValueKey('edit-$section')),
        );
        expect(edit.onPressed, isNull);
      }
      expect(tester.takeException(), isNull);
    },
  );
}
