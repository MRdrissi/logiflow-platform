import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:oidc/oidc.dart';

import 'package:mobile/app.dart';
import 'package:mobile/features/auth/data/services/oidc_service.dart';

class FakeOidcService implements OidcService {
  FakeOidcService({
    this.restoreSession = false,
    this.failInitialization = false,
    this.failSignIn = false,
    this.signInGate,
  });

  final bool restoreSession;
  final bool failInitialization;
  final bool failSignIn;
  final Completer<void>? signInGate;

  final _userController = StreamController<OidcUser?>.broadcast();

  final _eventController = StreamController<OidcEvent>.broadcast();

  String? _token;
  int _renewals = 0;

  @override
  bool get isAuthenticated => _token != null;

  @override
  String? get accessToken => _token;

  @override
  OidcUser? get currentUser => null;

  @override
  Stream<OidcUser?> userChanges() => _userController.stream;

  @override
  Stream<OidcEvent> events() => _eventController.stream;

  @override
  Future<void> initialize() async {
    if (failInitialization) {
      throw StateError('Keycloak unavailable');
    }

    if (restoreSession) {
      _token = 'test-token';
    }
  }

  @override
  Future<void> signIn() async {
    if (signInGate != null) {
      await signInGate!.future;
    }

    if (failSignIn) {
      throw StateError('Authentication failed');
    }

    _token = 'test-token';
  }

  @override
  Future<void> refresh() async {
    _renewals++;
    _token = 'test-token-$_renewals';
  }

  @override
  Future<void> signOut() async {
    _token = null;
  }

  @override
  Future<void> clearSession() async {
    _token = null;
  }

  @override
  Future<void> dispose() async {
    await _userController.close();
    await _eventController.close();
  }
}

Future<void> startApp(WidgetTester tester, FakeOidcService service) async {
  await tester.pumpWidget(LogiFlowApp(createService: () => service));

  await tester.pumpAndSettle();
}

Future<void> openLogin(WidgetTester tester) async {
  await tester.tap(find.text('Get started'));
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('Displays welcome when signed out', (tester) async {
    await startApp(tester, FakeOidcService());

    expect(find.text('LogiFlow'), findsOneWidget);
    expect(find.text('Get started'), findsOneWidget);
  });

  testWidgets('Displays login screen', (tester) async {
    await startApp(tester, FakeOidcService());

    await openLogin(tester);

    expect(find.text('Welcome back'), findsOneWidget);
    expect(find.text('Sign in securely'), findsOneWidget);
  });

  testWidgets('Displays loading during authentication', (tester) async {
    final gate = Completer<void>();

    await startApp(tester, FakeOidcService(signInGate: gate));

    await openLogin(tester);

    await tester.tap(find.text('Sign in securely'));
    await tester.pump();

    expect(find.byType(CircularProgressIndicator), findsOneWidget);

    gate.complete();

    await tester.pumpAndSettle();

    expect(find.text('Session active'), findsOneWidget);
  });

  testWidgets('Displays authentication failure', (tester) async {
    await startApp(tester, FakeOidcService(failSignIn: true));

    await openLogin(tester);

    await tester.tap(find.text('Sign in securely'));
    await tester.pumpAndSettle();

    expect(find.text('Something went wrong'), findsOneWidget);
    expect(find.text('Try again'), findsOneWidget);
  });

  testWidgets('Restores an authenticated session', (tester) async {
    await startApp(tester, FakeOidcService(restoreSession: true));

    expect(find.text('Session active'), findsOneWidget);
    expect(find.text('Get started'), findsNothing);
  });

  testWidgets('Refreshes the session', (tester) async {
    await startApp(tester, FakeOidcService(restoreSession: true));

    expect(find.text('0'), findsOneWidget);

    await tester.tap(find.text('Refresh session'));
    await tester.pumpAndSettle();

    expect(find.text('1'), findsOneWidget);
    expect(find.text('Session active'), findsOneWidget);
  });

  testWidgets('Signs out and returns to welcome', (tester) async {
    await startApp(tester, FakeOidcService(restoreSession: true));

    await tester.tap(find.text('Sign out'));
    await tester.pumpAndSettle();

    expect(find.text('Get started'), findsOneWidget);
    expect(find.text('Session active'), findsNothing);
  });

  testWidgets('Retries initialization after failure', (tester) async {
    var attempts = 0;

    await tester.pumpWidget(
      LogiFlowApp(
        createService: () {
          attempts++;

          return FakeOidcService(failInitialization: attempts == 1);
        },
      ),
    );

    await tester.pumpAndSettle();

    expect(find.text('Something went wrong'), findsOneWidget);
    expect(attempts, 1);

    await tester.tap(find.text('Try again'));

    // Allow asynchronous cleanup to complete outside FakeAsync.
    for (var i = 0; i < 10; i++) {
      await tester.runAsync(() async {
        await Future<void>.delayed(Duration.zero);
      });

      await tester.pump();

      if (find.text('Get started').evaluate().isNotEmpty) {
        break;
      }
    }

    expect(attempts, 2);
    expect(find.text('Get started'), findsOneWidget);
    expect(find.text('Something went wrong'), findsNothing);
    expect(find.byType(CircularProgressIndicator), findsNothing);
  });
}
