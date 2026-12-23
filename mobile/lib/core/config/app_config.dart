import 'package:flutter/foundation.dart';

class AppConfig {
  AppConfig._();

  static const String appName = 'LogiFlow';

  static const String apiBaseUrl = String.fromEnvironment(
    'API_BASE_URL',
    defaultValue: 'http://localhost:6064',
  );

  static const String oidcIssuer = String.fromEnvironment(
    'OIDC_ISSUER',
    defaultValue: 'http://localhost:6061/realms/smartdelivery',
  );

  static const String mobileClientId = 'flutter-mobile';

  static const String webClientId = 'flutter-web';

  static const String mobileRedirectUri = 'com.logiflow.mobile:/oauth2redirect';

  static const String webRedirectUri = String.fromEnvironment(
    'OIDC_WEB_REDIRECT_URI',
    defaultValue: 'http://localhost:6062/redirect.html',
  );

  static const List<String> oidcScopes = ['openid', 'profile', 'email'];

  static const String mobileLogoutRedirectUri = 'com.logiflow.mobile:/logout';

  static const String webLogoutRedirectUri = String.fromEnvironment(
    'OIDC_WEB_LOGOUT_REDIRECT_URI',
    defaultValue: 'http://localhost:6062/redirect.html',
  );

  static String get oidcClientId => kIsWeb ? webClientId : mobileClientId;

  static String get oidcRedirectUri =>
      kIsWeb ? webRedirectUri : mobileRedirectUri;

  static String get oidcLogoutRedirectUri =>
      kIsWeb ? webLogoutRedirectUri : mobileLogoutRedirectUri;
}
