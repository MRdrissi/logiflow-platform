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
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';
import 'package:mobile/features/deliveries/presentation/screens/delivery_detail_screen.dart';
import 'package:mobile/features/deliveries/presentation/screens/my_deliveries_screen.dart';

import 'features/deliveries/v2_fixtures.dart' as v2;
import 'features/driver/simulated_driver_gateway.dart';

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
  bool offline = false;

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
    if (offline) throw http.ClientException('Failed to fetch');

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

  /// The token expires and its automatic renewal fails.
  void expireOffline() {
    offline = true;
    _token = null;
    _eventController.add(
      OidcTokenRefreshFailedEvent.now(
        error: http.ClientException('Failed to fetch'),
        source: OidcTokenRefreshSource.autoExpiry,
        kind: OidcTokenRefreshFailureKind.transient,
        willRetry: false,
      ),
    );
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

http.Response _summaryPage(http.Request request, {bool withRows = false}) {
  final active = request.url.queryParameters['tab'] == 'ACTIVE';
  return http.Response.bytes(
    utf8.encode(
      jsonEncode({
        ...v2.emptyPage,
        'size': active ? 2 : 1,
        if (withRows) ...{
          'content': [
            if (active)
              v2.requested
            else
              {
                ...v2.cancelled,
                'id': 'a18a512b-7f91-44ac-8f07-c5e29e2db399',
                'reference': 'LF-PAST',
              },
          ],
          'totalElements': 1,
          'totalPages': 1,
        },
      }),
    ),
    200,
  );
}

Future<void> startApp(
  WidgetTester tester,
  FakeOidcService service, {
  MockClientHandler? gateway,
  MockClientHandler? dashboardGateway,
  SimulatedDriverGateway? driverGateway,
}) async {
  final driver = driverGateway ?? SimulatedDriverGateway();
  await tester.pumpWidget(
    LogiFlowApp(
      createService: () => service,
      createHttpClient: () => MockClient((request) async {
        if (request.url.path.startsWith('/api/drivers/me')) {
          return driver.respond(request);
        }
        final params = request.url.queryParameters;
        if (request.method == 'GET' &&
            request.url.path == '/api/deliveries' &&
            ((params['tab'] == 'ACTIVE' && params['size'] == '2') ||
                (params['tab'] == 'HISTORY' && params['size'] == '1'))) {
          if (dashboardGateway != null) return dashboardGateway(request);
          return _summaryPage(request);
        }
        if (gateway != null) return gateway(request);
        return profileResponse('client1', 'CLIENT');
      }),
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

    expect(find.text('Hello, Youssef!'), findsOneWidget);
    expect(find.text('Client Dashboard'), findsNothing);
  });

  testWidgets('Denies mobile access to ADMIN', (tester) async {
    await startApp(
      tester,
      FakeOidcService(restoreSession: true, roles: ['ADMIN']),
    );

    expect(find.text('Access denied'), findsOneWidget);
    expect(find.text('Client Dashboard'), findsNothing);
    expect(find.text('Hello, Youssef!'), findsNothing);
  });

  testWidgets('Denies conflicting mobile roles', (tester) async {
    await startApp(
      tester,
      FakeOidcService(restoreSession: true, roles: ['CLIENT', 'DRIVER']),
    );

    expect(find.text('Access denied'), findsOneWidget);
    expect(find.text('Client Dashboard'), findsNothing);
    expect(find.text('Hello, Youssef!'), findsNothing);
  });

  testWidgets('Denies users without mobile roles', (tester) async {
    await startApp(
      tester,
      FakeOidcService(restoreSession: true, roles: ['offline_access']),
    );

    expect(find.text('Access denied'), findsOneWidget);
    expect(find.text('Client Dashboard'), findsNothing);
    expect(find.text('Hello, Youssef!'), findsNothing);
  });

  testWidgets('Reevaluates access after role changes', (tester) async {
    final service = FakeOidcService(restoreSession: true, roles: ['CLIENT']);

    await startApp(tester, service);

    expect(find.text('Client Dashboard'), findsOneWidget);

    service.emitRoles(['DRIVER']);
    await tester.pumpAndSettle();

    expect(find.text('Hello, Youssef!'), findsOneWidget);
    expect(find.text('Client Dashboard'), findsNothing);

    service.emitRoles(['ADMIN']);
    await tester.pumpAndSettle();

    expect(find.text('Access denied'), findsOneWidget);
    expect(find.text('Hello, Youssef!'), findsNothing);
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

  Future<List<http.Request>> startClient(
    WidgetTester tester,
    FakeOidcService service, {
    Map<String, dynamic> page = v2.emptyPage,
    List<http.Request>? summaries,
    List<http.Request>? detailReads,
    bool withRows = false,
  }) async {
    final requests = <http.Request>[];
    await startApp(
      tester,
      service,
      dashboardGateway: (request) async {
        summaries?.add(request);
        return _summaryPage(request, withRows: withRows);
      },
      gateway: (request) async {
        if (request.url.path == '/api/me') {
          return profileResponse('client1', 'CLIENT');
        }
        final path = request.url.path;
        if (path.startsWith('/api/deliveries/')) {
          detailReads?.add(request);
          expect(request.method, 'GET');
          expect(
            request.headers['Authorization'],
            'Bearer ${service.accessToken}',
          );
          final id = request.url.pathSegments[2];
          const recentId = 'a18a512b-7f91-44ac-8f07-c5e29e2db399';
          final recent = withRows && id == recentId;
          final rows = (page['content'] as List).cast<Map<String, dynamic>>();
          final item = recent
              ? {...v2.cancelled, 'id': id, 'reference': 'LF-PAST'}
              : rows.firstWhere((row) => row['id'] == id);
          final body = path.endsWith('/history')
              ? {
                  'deliveryId': id,
                  'events': recent
                      ? v2.history['events']
                      : [(v2.history['events'] as List).last],
                }
              : item;
          return http.Response.bytes(utf8.encode(jsonEncode(body)), 200);
        }
        requests.add(request);
        return http.Response.bytes(
          utf8.encode(jsonEncode({...page, 'size': 20})),
          200,
        );
      },
    );
    return requests;
  }

  testWidgets(
    'Home loads both authenticated summaries and refreshes on return',
    (tester) async {
      final service = FakeOidcService(restoreSession: true);
      final summaries = <http.Request>[];
      final lists = await startClient(tester, service, summaries: summaries);
      expect(lists, isEmpty);
      expect(summaries, hasLength(2));
      expect(
        summaries.map((r) => r.url.queryParameters['tab']),
        unorderedEquals(['ACTIVE', 'HISTORY']),
      );
      for (final request in summaries) {
        expect(
          request.headers['Authorization'],
          'Bearer ${service.accessToken}',
        );
        expect(request.url.queryParameters['page'], '0');
        expect(request.url.queryParameters['sort'], 'createdAt,desc');
      }
      await tester.tap(find.text('Account'));
      await tester.pumpAndSettle();
      expect(summaries, hasLength(2));
      await tester.tap(find.text('Home'));
      await tester.pumpAndSettle();
      expect(summaries, hasLength(4));
      await tester.tap(find.text('Home'));
      await tester.pumpAndSettle();
      expect(summaries, hasLength(4));
      expect(lists, isEmpty);
    },
  );

  for (final tab in [DeliveryTab.active, DeliveryTab.history]) {
    testWidgets('View all opens ${tab.name} and Deliveries still opens All', (
      tester,
    ) async {
      final service = FakeOidcService(restoreSession: true);
      final lists = await startClient(tester, service);
      final shortcut = find.byKey(ValueKey(tab));
      await tester.ensureVisible(shortcut);
      await tester.pumpAndSettle();
      await tester.tap(shortcut);
      await tester.pumpAndSettle();
      expect(find.byType(MyDeliveriesScreen), findsOneWidget);
      expect(
        tester.widget<NavigationBar>(find.byType(NavigationBar)).selectedIndex,
        1,
      );
      expect(lists.single.url.queryParameters['tab'], tab.name.toUpperCase());
      expect(lists.single.url.queryParameters['size'], '20');
      expect(
        find.text(
          tab == DeliveryTab.active
              ? 'No active deliveries'
              : 'No past deliveries',
        ),
        findsOneWidget,
      );
      await tester.tap(find.text('Home'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Deliveries'));
      await tester.pumpAndSettle();
      expect(lists, hasLength(2));
      expect(lists.last.url.queryParameters['tab'], 'ALL');
    });
  }

  testWidgets('A recent card opens its details then returns to the dashboard', (
    tester,
  ) async {
    final service = FakeOidcService(restoreSession: true);
    final reads = <http.Request>[];
    final lists = await startClient(
      tester,
      service,
      withRows: true,
      detailReads: reads,
    );
    for (final label in ['LF-PAST', 'View delivery']) {
      final target = find.text(label);
      await tester.ensureVisible(target);
      await tester.pumpAndSettle();
      await tester.tap(target);
      await tester.pumpAndSettle();
    }
    final detail = tester.widget<DeliveryDetailScreen>(
      find.byType(DeliveryDetailScreen),
    );
    const id = 'a18a512b-7f91-44ac-8f07-c5e29e2db399';
    expect(detail.deliveryId, id);
    expect(reads.map((r) => r.url.path), [
      '/api/deliveries/$id',
      '/api/deliveries/$id/history',
    ]);
    expect(find.text('LF-PAST'), findsOneWidget);
    expect(find.text('Cancelled'), findsOneWidget);
    await tester.pageBack();
    await tester.pumpAndSettle();
    expect(find.text('Client Dashboard'), findsOneWidget);
    expect(find.text('View delivery'), findsOneWidget);
    expect(find.byType(MyDeliveriesScreen), findsNothing);
    expect(lists, isEmpty);
  });

  testWidgets('Navigates within client workspace', (tester) async {
    final service = FakeOidcService(restoreSession: true);
    final requests = await startClient(tester, service);
    expect(requests, isEmpty);

    await tester.tap(find.text('Deliveries'));
    await tester.pumpAndSettle();

    final request = requests.single;
    expect(request.method, 'GET');
    expect(request.url.path, '/api/deliveries');
    expect(request.headers['Authorization'], 'Bearer ${service.accessToken}');
    expect(request.url.queryParameters['tab'], 'ALL');
    expect(request.url.queryParameters['page'], '0');
    expect(find.text('No deliveries yet'), findsOneWidget);

    await tester.tap(find.text('Account'));
    await tester.pumpAndSettle();

    expect(find.text('Your account'), findsOneWidget);
    expect(find.text('CLIENT'), findsOneWidget);

    await tester.tap(find.text('Home'));
    await tester.pumpAndSettle();

    expect(find.text('Client Dashboard'), findsOneWidget);
  });

  testWidgets('Deliveries loads on demand and reselecting it does not reload', (
    tester,
  ) async {
    final service = FakeOidcService(restoreSession: true);
    final requests = await startClient(tester, service, page: v2.page);
    await tester.tap(find.text('Account'));
    await tester.pumpAndSettle();
    expect(requests, isEmpty);
    await tester.tap(find.text('Deliveries'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Deliveries'));
    await tester.pumpAndSettle();
    expect(requests.single.url.queryParameters['tab'], 'ALL');
    expect(find.text('LF-20270110-0042'), findsOneWidget);
    expect(find.byType(NavigationBar), findsOneWidget);
  });

  testWidgets(
    'Back from the selected delivery keeps the search and list position',
    (tester) async {
      final service = FakeOidcService(restoreSession: true);
      const selectedId = 'a18a512b-7f91-44ac-8f07-c5e29e2db322';
      final reads = <http.Request>[];
      final requests = await startClient(
        tester,
        service,
        detailReads: reads,
        page: {
          ...v2.page,
          'totalElements': 2,
          'content': [
            v2.requested,
            {
              ...v2.requested,
              'id': selectedId,
              'reference': 'LF-20270110-0041',
            },
          ],
        },
      );

      await tester.tap(find.text('Deliveries'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Active'));
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField), 'Rabat');
      await tester.pump(const Duration(milliseconds: 350));
      await tester.pumpAndSettle();
      expect(requests, hasLength(3));
      expect(requests.last.url.queryParameters['search'], 'Rabat');
      expect(requests.last.url.queryParameters['tab'], 'ACTIVE');

      final row = find.text('LF-20270110-0041');
      await tester.ensureVisible(row);
      await tester.tap(row);
      await tester.pumpAndSettle();
      final view = find.text('View delivery');
      await tester.ensureVisible(view);
      await tester.pumpAndSettle();
      final position = tester.getTopLeft(view);
      await tester.tap(view);
      await tester.pumpAndSettle();
      final details = tester.widget<DeliveryDetailScreen>(
        find.byType(DeliveryDetailScreen),
      );
      expect(details.deliveryId, selectedId);
      expect(reads.map((r) => r.url.path), [
        '/api/deliveries/$selectedId',
        '/api/deliveries/$selectedId/history',
      ]);
      expect(find.text('LF-20270110-0041'), findsOneWidget);

      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(find.byType(MyDeliveriesScreen), findsOneWidget);
      expect(tester.getTopLeft(view), position);
      expect(requests, hasLength(3));
      await tester.ensureVisible(find.byType(TextField));
      await tester.pumpAndSettle();
      expect(find.text('Rabat'), findsOneWidget);
      await tester.tap(find.text('Active'));
      await tester.pumpAndSettle();
      expect(requests, hasLength(3));
    },
  );

  testWidgets('Reopening Deliveries after Home requests a fresh first page', (
    tester,
  ) async {
    final service = FakeOidcService(restoreSession: true);
    final requests = await startClient(tester, service);
    for (final label in ['Deliveries', 'History', 'Home', 'Deliveries']) {
      await tester.tap(find.text(label));
      await tester.pumpAndSettle();
    }
    expect(requests.map((r) => r.url.queryParameters['tab']), [
      'ALL',
      'HISTORY',
      'ALL',
    ]);
    expect(requests.last.url.queryParameters['page'], '0');
  });

  testWidgets('Driver tabs stay separate from the client list', (tester) async {
    final requests = <String>[];
    await startApp(
      tester,
      FakeOidcService(restoreSession: true, roles: ['DRIVER']),
      dashboardGateway: (request) async {
        requests.add(request.url.path);
        return _summaryPage(request);
      },
      gateway: (request) async {
        requests.add(request.url.path);
        return profileResponse('driver1', 'DRIVER');
      },
    );
    for (final tab in ['Route', 'History', 'Home']) {
      await tester.tap(find.text(tab).last);
      await tester.pumpAndSettle();
      expect(find.byType(MyDeliveriesScreen), findsNothing);
    }
    expect(requests, isNot(contains('/api/deliveries')));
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

    await tester.tap(find.byTooltip('Account'));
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

  testWidgets('The route outlives the token without network', (tester) async {
    final service = FakeOidcService(restoreSession: true, roles: ['DRIVER']);
    final gateway = SimulatedDriverGateway();
    await startApp(tester, service, driverGateway: gateway);
    await tester.tap(find.text('Route'));
    await tester.pumpAndSettle();
    expect(find.text('0 of 2 stops completed'), findsOneWidget);

    service.expireOffline();
    gateway.intercept = (_) => throw http.ClientException('refused');
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.text("You're offline"), findsOneWidget);
    expect(find.text('0 of 2 stops completed'), findsOneWidget);

    service.offline = false;
    gateway.intercept = null;
    await tester.pump(const Duration(seconds: 30));
    await tester.pumpAndSettle();
    expect(find.text("You're offline"), findsNothing);
    expect(find.text('View stop'), findsOneWidget);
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
