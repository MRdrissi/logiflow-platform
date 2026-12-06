import 'dart:convert';

enum MobileRole { client, driver, denied }

class RoleGuard {
  RoleGuard._();

  static Set<String> extractRealmRoles(String? accessToken) {
    if (accessToken == null || accessToken.isEmpty) {
      return {};
    }

    try {
      final parts = accessToken.split('.');

      if (parts.length != 3) {
        return {};
      }

      final payload = utf8.decode(
        base64Url.decode(base64Url.normalize(parts[1])),
      );

      final claims = jsonDecode(payload);

      if (claims is! Map<String, dynamic>) {
        return {};
      }

      final realmAccess = claims['realm_access'];

      if (realmAccess is! Map<String, dynamic>) {
        return {};
      }

      final roles = realmAccess['roles'];

      if (roles is! List || roles.any((role) => role is! String)) {
        return {};
      }

      return roles.cast<String>().toSet();
    } on FormatException {
      return {};
    }
  }

  static MobileRole resolve(String? accessToken) {
    final roles = extractRealmRoles(accessToken);

    if (roles.contains('ADMIN')) {
      return MobileRole.denied;
    }

    final isClient = roles.contains('CLIENT');
    final isDriver = roles.contains('DRIVER');

    if (isClient && !isDriver) {
      return MobileRole.client;
    }

    if (isDriver && !isClient) {
      return MobileRole.driver;
    }

    return MobileRole.denied;
  }
}
