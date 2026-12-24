import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:oidc/oidc.dart';

import 'package:mobile/app.dart';
import 'package:mobile/features/client/presentation/screens/client_home_screen.dart';
import 'package:mobile/features/auth/data/services/oidc_service.dart';

import 'features/deliveries/v2_fixtures.dart' as v2;

class FakeOidcService implements OidcService {
  FakeOidcService({
    this.restoreSession = false,
    this.failInitialization = false,
    this.failSignIn = false,
    this.endedSession = false,
    this.signInGate,
    List<String> roles = const ['CLIENT'],
  }) : _roles = List<String>.of(roles);

  final bool restoreSession;
  final bool failInitialization;
  final bool failSignIn;
  final bool endedSession;
  final Completer<void>? signInGate;

  final _userController = StreamController<OidcUser?>.broadcast();

  final _eventController = StreamController<OidcEvent>.broadcast();

  List<String> _roles;
  String? _token;
  int _renewals = 0;

  String _encodeSegment(Object value) {
    return base64Url.encode(utf8.encode(jsonEncode(value))).replaceAll('=', '');
  }

  String _createToken() {
    final header = _encodeSegment({'alg': 'RS256', 'typ': 'JWT'});

    final payload = _encodeSegment({
      'realm_access': {'roles': _roles},
      'test_renewals': _renewals,
    });

    return '$header.$payload.test-signature';
  }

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
      _token = _createToken();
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

    _token = _createToken();
  }

  @override
  Future<void> refresh() async {
    if (endedSession) {
      final error = StateError('Session ended');

      _eventController.add(
        OidcTokenRefreshFailedEvent.now(
          error: error,
          source: OidcTokenRefreshSource.manual,
          kind: OidcTokenRefreshFailureKind.terminal,
          willRetry: false,
        ),
      );

      throw error;
    }

    _renewals++;
    _token = _createToken();
  }

  void emitRoles(List<String> roles) {
    _roles = roles;
    _renewals++;
    _token = _createToken();

    _userController.add(null);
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

http.Response profileResponse(String username, String role) {
  return http.Response(
    jsonEncode({
      'subject': 'test-subject',
      'username': username,
      'roles': [role],
    }),
    200,
  );
}

Future<void> startApp(
  WidgetTester tester,
  FakeOidcService service, {
  MockClientHandler? gateway,
}) async {
  await tester.pumpWidget(
    LogiFlowApp(
      createService: () => service,
      createHttpClient: () => MockClient(
        gateway ?? (_) async => profileResponse('client1', 'CLIENT'),
      ),
    ),
  );

  await tester.pumpAndSettle();
}

Future<void> openLogin(WidgetTester tester) async {
  await tester.tap(find.text('Get started'));
  await tester.pumpAndSettle();
}

void main() {
  // --------------------------------------------------
  // Session management
  // --------------------------------------------------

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

    expect(find.text('Client Dashboard'), findsOneWidget);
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

    expect(find.text('Client Dashboard'), findsOneWidget);
    expect(find.text('Get started'), findsNothing);
  });

  testWidgets('Refreshes the session', (tester) async {
    await startApp(tester, FakeOidcService(restoreSession: true));

    await tester.tap(find.text('Account'));
    await tester.pumpAndSettle();

    expect(find.text('0'), findsOneWidget);

    await tester.ensureVisible(find.text('Refresh session'));
    await tester.tap(find.text('Refresh session'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Account'));
    await tester.pumpAndSettle();

    expect(find.text('1'), findsOneWidget);
    expect(find.text('Session active'), findsOneWidget);
  });

  testWidgets('Signs out and returns to welcome', (tester) async {
    await startApp(tester, FakeOidcService(restoreSession: true));

    await tester.tap(find.byTooltip('Sign out'));
    await tester.pumpAndSettle();

    expect(find.text('Get started'), findsOneWidget);
    expect(find.text('Client Dashboard'), findsNothing);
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

  // --------------------------------------------------
  // Role-based access control
  // --------------------------------------------------

  testWidgets('Routes DRIVER to driver workspace', (tester) async {
    await startApp(
      tester,
      FakeOidcService(restoreSession: true, roles: ['DRIVER']),
    );

    expect(find.text('Driver Dashboard'), findsOneWidget);
    expect(find.text('Client Dashboard'), findsNothing);
  });

  testWidgets('Denies mobile access to ADMIN', (tester) async {
    await startApp(
      tester,
      FakeOidcService(restoreSession: true, roles: ['ADMIN']),
    );

    expect(find.text('Access denied'), findsOneWidget);
    expect(find.text('Client Dashboard'), findsNothing);
    expect(find.text('Driver Dashboard'), findsNothing);
  });

  testWidgets('Denies conflicting mobile roles', (tester) async {
    await startApp(
      tester,
      FakeOidcService(restoreSession: true, roles: ['CLIENT', 'DRIVER']),
    );

    expect(find.text('Access denied'), findsOneWidget);
    expect(find.text('Client Dashboard'), findsNothing);
    expect(find.text('Driver Dashboard'), findsNothing);
  });

  testWidgets('Denies users without mobile roles', (tester) async {
    await startApp(
      tester,
      FakeOidcService(restoreSession: true, roles: ['offline_access']),
    );

    expect(find.text('Access denied'), findsOneWidget);
    expect(find.text('Client Dashboard'), findsNothing);
    expect(find.text('Driver Dashboard'), findsNothing);
  });

  testWidgets('Reevaluates access after role changes', (tester) async {
    final service = FakeOidcService(restoreSession: true, roles: ['CLIENT']);

    await startApp(tester, service);

    expect(find.text('Client Dashboard'), findsOneWidget);

    service.emitRoles(['DRIVER']);
    await tester.pumpAndSettle();

    expect(find.text('Driver Dashboard'), findsOneWidget);
    expect(find.text('Client Dashboard'), findsNothing);

    service.emitRoles(['ADMIN']);
    await tester.pumpAndSettle();

    expect(find.text('Access denied'), findsOneWidget);
    expect(find.text('Driver Dashboard'), findsNothing);
    expect(find.text('Client Dashboard'), findsNothing);
  });

  // --------------------------------------------------
  // Workspace navigation
  // --------------------------------------------------

  testWidgets('Delivery repository uses the active OIDC session', (
    tester,
  ) async {
    final service = FakeOidcService(restoreSession: true);
    final tokens = <String?>[];
    await startApp(
      tester,
      service,
      gateway: (request) async {
        if (request.url.path == '/api/me') {
          return profileResponse('client1', 'CLIENT');
        }
        expect(request.url.path, '/api/deliveries');
        tokens.add(request.headers['Authorization']);
        if (tokens.length == 1) return http.Response('', 401);
        return http.Response(jsonEncode(v2.emptyPage), 200);
      },
    );

    final original = service.accessToken;
    final home = tester.widget<ClientHomeScreen>(find.byType(ClientHomeScreen));
    final page = await home.deliveries.list();
    await tester.pumpAndSettle();

    expect(page.content, isEmpty);
    expect(original, isNotNull);
    expect(service.accessToken, isNot(original));
    expect(tokens, ['Bearer $original', 'Bearer ${service.accessToken}']);
  });

  testWidgets('Navigates within client workspace', (tester) async {
    await startApp(tester, FakeOidcService(restoreSession: true));

    await tester.tap(find.text('Open deliveries'));
    await tester.pumpAndSettle();

    expect(
      find.text('Delivery services are not connected yet.'),
      findsOneWidget,
    );

    await tester.tap(find.text('Account'));
    await tester.pumpAndSettle();

    expect(find.text('Your account'), findsOneWidget);
    expect(find.text('CLIENT'), findsOneWidget);

    await tester.tap(find.text('Home'));
    await tester.pumpAndSettle();

    expect(find.text('Client Dashboard'), findsOneWidget);
  });

  // --------------------------------------------------
  // Backend identity
  // --------------------------------------------------

  testWidgets('Displays the identity verified by the backend', (tester) async {
    await startApp(
      tester,
      FakeOidcService(restoreSession: true, roles: ['DRIVER']),
      gateway: (_) async => profileResponse('driver1', 'DRIVER'),
    );

    await tester.tap(find.text('Account'));
    await tester.pumpAndSettle();

    expect(find.text('driver1'), findsOneWidget);
    expect(find.text('Verified roles: DRIVER'), findsOneWidget);
  });

  testWidgets('Recovers from a network error', (tester) async {
    var available = false;

    await startApp(
      tester,
      FakeOidcService(restoreSession: true),
      gateway: (_) async => available
          ? profileResponse('client1', 'CLIENT')
          : throw http.ClientException('Connection refused'),
    );

    await tester.tap(find.text('Account'));
    await tester.pumpAndSettle();

    expect(find.text('Unable to load your profile'), findsOneWidget);
    expect(find.textContaining('Unable to reach the server'), findsOneWidget);
    expect(find.text('Session active'), findsOneWidget);

    available = true;

    await tester.tap(find.text('Try again'));
    await tester.pumpAndSettle();

    expect(find.text('client1'), findsOneWidget);
    expect(find.text('Unable to load your profile'), findsNothing);
  });

  testWidgets('Renews the token silently after 401', (tester) async {
    var calls = 0;

    await startApp(
      tester,
      FakeOidcService(restoreSession: true),
      gateway: (_) async => ++calls == 1
          ? http.Response('', 401)
          : profileResponse('client1', 'CLIENT'),
    );

    await tester.tap(find.text('Account'));
    await tester.pumpAndSettle();

    expect(calls, 2);
    expect(find.text('Your account'), findsOneWidget);
    expect(find.text('client1'), findsOneWidget);
  });

  testWidgets('Returns to login when the session has ended', (tester) async {
    await startApp(
      tester,
      FakeOidcService(restoreSession: true, endedSession: true),
      gateway: (_) async => http.Response('', 401),
    );

    await tester.tap(find.text('Account'));
    await tester.pumpAndSettle();

    expect(find.text('Welcome back'), findsOneWidget);
    expect(find.text('Your account'), findsNothing);
  });
}
