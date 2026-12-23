import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/features/auth/domain/authorization/role_guard.dart';

String encodeSegment(Object value) {
  return base64Url.encode(utf8.encode(jsonEncode(value))).replaceAll('=', '');
}

String testToken(List<String> roles) {
  final header = encodeSegment({'alg': 'RS256', 'typ': 'JWT'});

  final payload = encodeSegment({
    'realm_access': {'roles': roles},
  });

  return '$header.$payload.test-signature';
}

void main() {
  group('RoleGuard', () {
    test('Allows CLIENT', () {
      expect(RoleGuard.resolve(testToken(['CLIENT'])), MobileRole.client);
    });

    test('Allows DRIVER', () {
      expect(RoleGuard.resolve(testToken(['DRIVER'])), MobileRole.driver);
    });

    test('Denies ADMIN', () {
      expect(RoleGuard.resolve(testToken(['ADMIN'])), MobileRole.denied);
    });

    test('Ignores technical Keycloak roles', () {
      expect(
        RoleGuard.resolve(
          testToken([
            'default-roles-smartdelivery',
            'offline_access',
            'uma_authorization',
            'CLIENT',
          ]),
        ),
        MobileRole.client,
      );
    });

    test('Denies users without business roles', () {
      expect(
        RoleGuard.resolve(testToken(['offline_access'])),
        MobileRole.denied,
      );
    });

    test('Denies conflicting mobile roles', () {
      expect(
        RoleGuard.resolve(testToken(['CLIENT', 'DRIVER'])),
        MobileRole.denied,
      );
    });

    test('Denies ADMIN with a mobile role', () {
      expect(
        RoleGuard.resolve(testToken(['ADMIN', 'CLIENT'])),
        MobileRole.denied,
      );
    });

    test('Denies missing token', () {
      expect(RoleGuard.resolve(null), MobileRole.denied);
    });

    test('Denies malformed token', () {
      expect(RoleGuard.resolve('invalid-token'), MobileRole.denied);
    });
  });
}
