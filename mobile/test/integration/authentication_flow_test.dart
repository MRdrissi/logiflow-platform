import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;

import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/features/account/data/profile_service.dart';
import 'package:mobile/features/auth/domain/authorization/role_guard.dart';
import 'package:mobile/features/auth/presentation/controllers/session_controller.dart';

import 'keycloak_oidc_service.dart';

const _username = 'client1';
const _passwordVariable = 'KEYCLOAK_TEST_CLIENT_PASSWORD';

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
        service = KeycloakOidcService(_username, password);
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
