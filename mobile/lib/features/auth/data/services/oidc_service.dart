import 'package:flutter/foundation.dart';
import 'package:oidc/oidc.dart';

import '../../../../core/config/app_config.dart';
import '../storage/session_store.dart';

class OidcService {
  final OidcUserManager _manager = OidcUserManager.lazy(
    discoveryDocumentUri: OidcUtils.getOpenIdConfigWellKnownUri(
      Uri.parse(AppConfig.oidcIssuer),
    ),
    clientCredentials: OidcClientAuthentication.none(
      clientId: AppConfig.oidcClientId,
    ),
    store: SessionStore(),
    settings: OidcUserManagerSettings(
      redirectUri: Uri.parse(AppConfig.oidcRedirectUri),
      postLogoutRedirectUri: Uri.parse(AppConfig.oidcLogoutRedirectUri),
      scope: AppConfig.oidcScopes,
      initMode: OidcInitMode.blockingValidate,
      supportOfflineAuth: false,
      strictIssuerValidation: true,
      revokeTokensOnLogout: true,
      options: const OidcPlatformSpecificOptions(
        web: OidcPlatformSpecificOptions_Web(
          navigationMode:
              OidcPlatformSpecificOptions_Web_NavigationMode.samePage,
        ),
      ),
    ),
  );

  OidcUser? get currentUser => _manager.currentUser;

  bool get isAuthenticated {
    final token = currentUser?.token;

    return token != null &&
        token.accessToken != null &&
        !token.isAccessTokenExpired();
  }

  String? get accessToken =>
      isAuthenticated ? currentUser?.token.accessToken : null;

  Stream<OidcUser?> userChanges() => _manager.userChanges();

  Stream<OidcEvent> events() => _manager.events();

  Future<void> initialize() async {
    await _manager.init();
  }

  Future<void> signIn() async {
    final user = await _manager.loginAuthorizationCodeFlow(
      originalUri: kIsWeb ? Uri.base : null,
    );

    if (!kIsWeb && user == null) {
      throw StateError('Authentication was not completed.');
    }
  }

  Future<void> signOut() async {
    await _manager.logout(originalUri: kIsWeb ? Uri.base : null);
  }

  Future<void> refresh() async {
    final user = await _manager.refreshToken();

    if (user == null) {
      throw StateError('Token refresh was not completed.');
    }
  }

  Future<void> clearSession() async {
    await _manager.forgetUser();
  }

  Future<void> dispose() async {
    await _manager.dispose();
  }
}
