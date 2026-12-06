import 'package:oidc/oidc.dart';

import '../../../../core/config/app_config.dart';

class OidcService {
  final OidcUserManager _manager = OidcUserManager.lazy(
    discoveryDocumentUri: OidcUtils.getOpenIdConfigWellKnownUri(
      Uri.parse(AppConfig.oidcIssuer),
    ),
    clientCredentials: OidcClientAuthentication.none(
      clientId: AppConfig.oidcClientId,
    ),
    store: OidcMemoryStore(),
    settings: OidcUserManagerSettings(
      redirectUri: Uri.parse(AppConfig.oidcRedirectUri),
      scope: AppConfig.oidcScopes,
      options: const OidcPlatformSpecificOptions(
        web: OidcPlatformSpecificOptions_Web(
          navigationMode:
              OidcPlatformSpecificOptions_Web_NavigationMode.newPage,
        ),
      ),
    ),
  );

  OidcUser? get currentUser => _manager.currentUser;

  Future<void> initialize() async {
    await _manager.init();
  }

  Future<void> signIn() async {
    final user = await _manager.loginAuthorizationCodeFlow();

    if (user == null) {
      throw StateError('Authentication was not completed.');
    }
  }
}
