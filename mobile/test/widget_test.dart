import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:mobile/app.dart';

void main() {
  testWidgets('Displays the welcome screen', (tester) async {
    await tester.pumpWidget(const LogiFlowApp());

    expect(find.text('LogiFlow'), findsOneWidget);
    expect(find.text('Get started'), findsOneWidget);
  });

  testWidgets('Navigates to the login screen', (tester) async {
    await tester.pumpWidget(const LogiFlowApp());

    await tester.tap(find.text('Get started'));
    await tester.pumpAndSettle();

    expect(find.text('Welcome back'), findsOneWidget);
    expect(find.text('Sign in securely'), findsOneWidget);
  });

  testWidgets('Displays loading while sign-in is pending', (tester) async {
    final completer = Completer<void>();

    await tester.pumpWidget(LogiFlowApp(onSignIn: () => completer.future));

    await tester.tap(find.text('Get started'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Sign in securely'));
    await tester.pump();

    expect(find.byType(CircularProgressIndicator), findsOneWidget);

    completer.complete();

    await tester.pumpAndSettle();

    expect(find.text('Sign in securely'), findsOneWidget);
  });

  testWidgets('Displays an error and allows retry', (tester) async {
    await tester.pumpWidget(
      LogiFlowApp(
        onSignIn: () async {
          throw StateError('Authentication failed');
        },
      ),
    );

    await tester.tap(find.text('Get started'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Sign in securely'));
    await tester.pumpAndSettle();

    expect(find.text('Something went wrong'), findsOneWidget);

    await tester.tap(find.text('Try again'));
    await tester.pumpAndSettle();

    expect(find.text('Sign in securely'), findsOneWidget);
  });

  testWidgets('Displays authentication success', (tester) async {
    await tester.pumpWidget(LogiFlowApp(onSignIn: () async {}));

    await tester.tap(find.text('Get started'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Sign in securely'));
    await tester.pumpAndSettle();

    expect(find.text('Authentication successful'), findsOneWidget);
  });
}
