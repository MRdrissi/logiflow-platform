import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:oidc/oidc.dart';
import 'package:oidc_core/oidc_core.dart';

import 'package:mobile/core/config/app_config.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/features/account/data/profile_service.dart';
import 'package:mobile/features/auth/data/services/oidc_service.dart';
import 'package:mobile/features/auth/domain/authorization/role_guard.dart';
import 'package:mobile/features/auth/presentation/controllers/session_controller.dart';

const _username = 'client1';
const _passwordVariable = 'KEYCLOAK_TEST_CLIENT_PASSWORD';

/// Replaces only the browser: tokens are issued by the real Keycloak server
/// through Authorization Code Flow with PKCE, using the flutter-web client.
class KeycloakOidcService implements OidcService {
  KeycloakOidcService(this._password);

  final String _password;
  final _client = http.Client();
  final _cookies = <String, String>{};
  final _userController = StreamController<OidcUser?>.broadcast();
  final _eventController = StreamController<OidcEvent>.broadcast();

  late Map<String, dynamic> _metadata;
  Map<String, dynamic>? _tokens;

  /// Kept because the session controller only exposes a generic message.
  Object? lastError;

  String? get refreshToken => _tokens?['refresh_token'] as String?;

  @override
  bool get isAuthenticated => _tokens != null;

  @override
  String? get accessToken => _tokens?['access_token'] as String?;

  @override
  OidcUser? get currentUser => null;

  @override
  Stream<OidcUser?> userChanges() => _userController.stream;

  @override
  Stream<OidcEvent> events() => _eventController.stream;

  @override
  Future<void> initialize() => _record(() async {
    final response = await _client.get(
      Uri.parse('${AppConfig.oidcIssuer}/.well-known/openid-configuration'),
    );

    _metadata = jsonDecode(response.body) as Map<String, dynamic>;
  });

  @override
  Future<void> signIn() => _record(() async {
    final pkce = OidcPkcePair.generate();
    final state = OidcPkcePair.generateVerifier();

    final loginPage = await _browse(
      'GET',
      _endpoint('authorization_endpoint').replace(
        queryParameters: {
          'client_id': AppConfig.webClientId,
          'redirect_uri': AppConfig.webRedirectUri,
          'response_type': 'code',
          'scope': AppConfig.oidcScopes.join(' '),
          'state': state,
          'code_challenge': pkce.codeChallenge,
          'code_challenge_method': 'S256',
        },
      ),
    );

    final action = RegExp(r'id="kc-form-login"[^>]*action="([^"]+)"')
        .firstMatch(loginPage.body)
        ?.group(1);

    if (action == null) {
      throw StateError('Keycloak login form not found.');
    }

    final callback = await _browse(
      'POST',
      Uri.parse(action.replaceAll('&amp;', '&')),
      form: {'username': _username, 'password': _password},
    );

    final location = callback.headers['location'];

    if (callback.statusCode != 302 ||
        location == null ||
        !location.startsWith(AppConfig.webRedirectUri)) {
      throw StateError('Keycloak rejected the login.');
    }

    final parameters = Uri.parse(location).queryParameters;

    if (parameters['state'] != state) {
      throw StateError('Unexpected OIDC state.');
    }

    _tokens = await _requestTokens({
      'grant_type': 'authorization_code',
      'redirect_uri': AppConfig.webRedirectUri,
      'code': parameters['code'] ?? '',
      'code_verifier': pkce.codeVerifier,
    });
  });

  @override
  Future<void> refresh() => _record(() async {
    _tokens = {...?_tokens, ...await exchangeRefreshToken(refreshToken ?? '')};
    _userController.add(null);
  });

  Future<Map<String, dynamic>> exchangeRefreshToken(String token) =>
      _requestTokens({'grant_type': 'refresh_token', 'refresh_token': token});

  @override
  Future<void> signOut() => _record(() async {
    final response = await _browse(
      'GET',
      _endpoint('end_session_endpoint').replace(
        queryParameters: {
          'id_token_hint': _tokens?['id_token'] as String? ?? '',
          'post_logout_redirect_uri': AppConfig.webLogoutRedirectUri,
        },
      ),
    );

    if (response.statusCode != 302) {
      throw StateError('Keycloak logout failed: ${response.statusCode}.');
    }

    _tokens = null;
  });

  @override
  Future<void> clearSession() async {
    _tokens = null;
  }

  @override
  Future<void> dispose() async {
    _client.close();

    await _userController.close();
    await _eventController.close();
  }

  Uri _endpoint(String name) => Uri.parse(_metadata[name] as String);

  Future<void> _record(Future<void> Function() action) async {
    try {
      await action();
    } catch (error) {
      lastError = error;

      rethrow;
    }
  }

  /// Sends a request as a browser would, without following redirects.
  Future<http.Response> _browse(
    String method,
    Uri uri, {
    Map<String, String>? form,
  }) async {
    final request = http.Request(method, uri)
      ..followRedirects = false
      ..headers['Cookie'] = _cookies.entries
          .map((cookie) => '${cookie.key}=${cookie.value}')
          .join('; ');

    if (form != null) {
      request.bodyFields = form;
    }

    final response = await http.Response.fromStream(
      await _client.send(request),
    );

    for (final header
        in response.headersSplitValues['set-cookie'] ?? const <String>[]) {
      final pair = header.split(';').first;
      final separator = pair.indexOf('=');

      _cookies[pair.substring(0, separator)] = pair.substring(separator + 1);
    }

    return response;
  }

  Future<Map<String, dynamic>> _requestTokens(Map<String, String> body) async {
    final response = await _client.post(
      _endpoint('token_endpoint'),
      body: {'client_id': AppConfig.webClientId, ...body},
    );

    final content = jsonDecode(response.body) as Map<String, dynamic>;

    if (response.statusCode != 200) {
      // Contains the OAuth2 error code only, never a token.
      throw StateError('Token request failed: ${content['error']}.');
    }

    return content;
  }
}

/// Requires Keycloak, the API Gateway and the Backend API to be running.
void main() {
  final password = Platform.environment[_passwordVariable] ?? '';

  group(
    'Authentication flow',
    () {
      late KeycloakOidcService service;
      late SessionController controller;
      late http.Client httpClient;

      setUp(() async {
        service = KeycloakOidcService(password);
        controller = SessionController(() => service);
        httpClient = http.Client();

        await controller.initialize();

        expect(
          controller.status,
          SessionStatus.signedOut,
          reason: '${service.lastError}',
        );

        await controller.signIn();

        expect(
          controller.status,
          SessionStatus.signedIn,
          reason: '${service.lastError}',
        );
      });

      tearDown(() async {
        if (service.isAuthenticated) {
          await controller.signOut();
        }

        httpClient.close();
        controller.dispose();
      });

      ProfileService createProfileService({String? Function()? accessToken}) {
        return ProfileService(
          ApiClient(
            client: httpClient,
            accessToken: accessToken ?? () => controller.accessToken,
            renewAccessToken: controller.renewAccessToken,
          ),
        );
      }

      test('Signs in, loads the profile, refreshes and signs out', () async {
        final profileService = createProfileService();

        expect(controller.role, MobileRole.client);

        final profile = await profileService.fetchProfile();

        expect(profile.username, _username);
        expect(profile.roles, ['CLIENT']);

        final previousToken = controller.accessToken;

        await controller.refresh();

        expect(
          controller.status,
          SessionStatus.signedIn,
          reason: '${service.lastError}',
        );
        expect(controller.accessToken == previousToken, isFalse);
        expect(controller.refreshCount, 1);
        expect((await profileService.fetchProfile()).username, _username);

        final endedRefreshToken = service.refreshToken!;

        await controller.signOut();

        expect(
          controller.status,
          SessionStatus.signedOut,
          reason: '${service.lastError}',
        );
        expect(controller.accessToken, isNull);

        await expectLater(
          service.exchangeRefreshToken(endedRefreshToken),
          throwsA(
            isA<StateError>().having(
              (error) => error.message,
              'message',
              contains('invalid_grant'),
            ),
          ),
        );
      });

      test('Renews the token after a 401 from the Gateway', () async {
        final previousToken = controller.accessToken;

        final profile = await createProfileService(
          accessToken: () => 'invalid-token',
        ).fetchProfile();

        expect(profile.username, _username);
        expect(controller.accessToken == previousToken, isFalse);
      });
    },
    skip: password.isEmpty
        ? 'Set $_passwordVariable and start the infrastructure.'
        : false,
  );
}
