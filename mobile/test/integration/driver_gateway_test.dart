import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/features/auth/domain/authorization/role_guard.dart';
import 'package:mobile/features/auth/presentation/controllers/session_controller.dart';
import 'package:mobile/features/driver/data/driver_api_service.dart';
import 'package:mobile/features/driver/data/driver_repository.dart';
import 'package:mobile/features/driver/domain/driver.dart';

import 'keycloak_oidc_service.dart';

const _unknownDelivery = '00000000-0000-4000-8000-000000000000';

Matcher _fails(DriverFailure kind) =>
    throwsA(isA<DriverException>().having((e) => e.failure, 'failure', kind));

/// Requires Keycloak, the API Gateway and driver-service to be running.
void main() {
  Future<DriverRepository> signIn(String username, String password) async {
    final service = KeycloakOidcService(username, password);
    final controller = SessionController(() => service);
    final httpClient = http.Client();
    addTearDown(() async {
      if (service.isAuthenticated) await controller.signOut();
      httpClient.close();
      controller.dispose();
    });

    await controller.initialize();
    await controller.signIn();
    expect(
      controller.status,
      SessionStatus.signedIn,
      reason: '${service.lastError}',
    );
    expect(controller.role, MobileRole.driver);

    return DriverRepository(
      DriverApiService(
        ApiClient(
          client: httpClient,
          accessToken: () => controller.accessToken,
          renewAccessToken: controller.renewAccessToken,
        ),
      ),
    );
  }

  final testPassword =
      Platform.environment['KEYCLOAK_TEST_DRIVER_PASSWORD'] ?? '';

  // The Keycloak test user driver1 has the role but no driver profile.
  test(
    'Types the errors of an account without a driver profile',
    () async {
      final repository = await signIn('driver1', testPassword);
      for (final call in [
        repository.profile,
        repository.startShift,
        repository.missions,
        repository.currentRoute,
        () => repository.acknowledge(_unknownDelivery),
      ]) {
        await expectLater(call(), _fails(DriverFailure.profileNotFound));
      }
    },
    skip: testPassword.isEmpty
        ? 'Set KEYCLOAK_TEST_DRIVER_PASSWORD and start the infrastructure.'
        : false,
  );

  final email = Platform.environment['LOGIFLOW_DRIVER_EMAIL'] ?? '';
  final password = Platform.environment['LOGIFLOW_DRIVER_PASSWORD'] ?? '';

  // Never acknowledges a mission: that cannot be undone.
  test(
    'Reads the data of a driver and restores the shift',
    () async {
      final repository = await signIn(email, password);

      final driver = await repository.profile();
      expect(driver.accountStatus, DriverAccountStatus.active);

      if (!driver.onShift) {
        final started = await repository.startShift();
        expect(started.shiftStartedAt, isNotNull);
        final repeated = await repository.startShift();
        expect(repeated.shiftStartedAt, started.shiftStartedAt);
        expect((await repository.endShift()).onShift, isFalse);
      }

      final missions = await repository.missions();
      for (final mission in missions) {
        final detail = await repository.mission(mission.deliveryId);
        expect(detail.reference, mission.reference);
        final route = await repository.route(mission.routeReference);
        expect(route.date, mission.routeDate);
        expect(
          route.stops.where((stop) => stop.deliveryId == mission.deliveryId),
          hasLength(mission.isRemoved ? 0 : 2),
        );
      }
      final route = await repository.currentRoute();
      // Evidence of what the account really covered, without personal data.
      stdout.writeln(
        '${missions.length} missions checked '
        '(${missions.map((m) => m.status.name).join(', ')}), '
        'current route: ${route?.reference ?? 'none'}',
      );

      await expectLater(
        repository.mission(_unknownDelivery),
        _fails(DriverFailure.missionNotFound),
      );
      await expectLater(
        repository.route('RT-UNKNOWN'),
        _fails(DriverFailure.routeNotFound),
      );
    },
    skip: email.isEmpty || password.isEmpty
        ? 'Set LOGIFLOW_DRIVER_EMAIL and LOGIFLOW_DRIVER_PASSWORD.'
        : false,
  );
}
