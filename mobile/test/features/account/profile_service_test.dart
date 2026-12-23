import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/features/account/data/profile_service.dart';

ProfileService createService(String body) {
  return ProfileService(
    ApiClient(
      client: MockClient((request) async {
        expect(request.url.path, '/api/me');

        return http.Response(body, 200);
      }),
      accessToken: () => 'test-token',
      renewAccessToken: () async => null,
    ),
  );
}

void main() {
  group('ProfileService', () {
    test('Parses the authenticated identity', () async {
      final profile = await createService(
        '{"subject":"user-id","username":"client1","roles":["CLIENT"]}',
      ).fetchProfile();

      expect(profile.subject, 'user-id');
      expect(profile.username, 'client1');
      expect(profile.roles, ['CLIENT']);
    });

    test('Rejects incomplete or malformed identities', () async {
      for (final body in [
        '{}',
        '{"subject":"user-id","username":null,"roles":[]}',
        '{"subject":"user-id","username":"client1","roles":[1]}',
      ]) {
        await expectLater(
          createService(body).fetchProfile(),
          throwsA(
            isA<ApiException>().having(
              (error) => error.failure,
              'failure',
              ApiFailure.unavailable,
            ),
          ),
        );
      }
    });
  });
}
