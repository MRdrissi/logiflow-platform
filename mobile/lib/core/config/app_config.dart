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
}
