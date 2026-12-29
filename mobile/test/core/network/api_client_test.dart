import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:mobile/core/config/app_config.dart';
import 'package:mobile/core/network/api_client.dart';

Matcher throwsFailure(ApiFailure failure) => throwsA(
  isA<ApiException>().having((error) => error.failure, 'failure', failure),
);

void main() {
  late List<http.Request> requests;
  late int renewals;

  setUp(() {
    requests = [];
    renewals = 0;
  });

  ApiClient createClient(
    FutureOr<http.Response> Function(http.Request request) respond, {
    String? token = 'initial-token',
    String? renewedToken = 'renewed-token',
    Duration timeout = const Duration(seconds: 10),
  }) {
    return ApiClient(
      client: MockClient((request) async {
        requests.add(request);

        return respond(request);
      }),
      accessToken: () => token,
      renewAccessToken: () async {
        renewals++;

        return renewedToken;
      },
      timeout: timeout,
    );
  }

  List<String?> sentTokens() =>
      requests.map((request) => request.headers['Authorization']).toList();

  group('ApiClient', () {
    test('Calls the Gateway with the Bearer token', () async {
      final client = createClient((_) => http.Response('{"ok":true}', 200));

      expect(await client.getJson('/api/me'), {'ok': true});
      expect(requests.single.method, 'GET');
      expect(requests.single.url.toString(), '${AppConfig.apiBaseUrl}/api/me');
      expect(sentTokens(), ['Bearer initial-token']);
      expect(renewals, 0);
    });

    test('Renews the token and retries after 401', () async {
      final client = createClient(
        (request) => request.headers['Authorization'] == 'Bearer renewed-token'
            ? http.Response('{"ok":true}', 200)
            : http.Response('', 401),
      );

      expect(await client.getJson('/api/me'), {'ok': true});
      expect(sentTokens(), ['Bearer initial-token', 'Bearer renewed-token']);
      expect(renewals, 1);
    });

    test('Stops after a second 401', () async {
      final client = createClient((_) => http.Response('', 401));

      await expectLater(
        client.getJson('/api/me'),
        throwsFailure(ApiFailure.unauthorized),
      );
      expect(requests, hasLength(2));
      expect(renewals, 1);
    });

    test('Does not retry when renewal fails', () async {
      final client = createClient(
        (_) => http.Response('', 401),
        renewedToken: null,
      );

      await expectLater(
        client.getJson('/api/me'),
        throwsFailure(ApiFailure.unauthorized),
      );
      expect(requests, hasLength(1));
    });

    test('Renews a missing token before calling the Gateway', () async {
      final client = createClient(
        (_) => http.Response('{"ok":true}', 200),
        token: null,
      );

      await client.getJson('/api/me');

      expect(sentTokens(), ['Bearer renewed-token']);
    });

    test('Reports 403 without renewing the token', () async {
      final client = createClient((_) => http.Response('', 403));

      await expectLater(
        client.getJson('/api/me'),
        throwsFailure(ApiFailure.forbidden),
      );
      expect(renewals, 0);
    });

    test('Reports server errors', () async {
      final client = createClient((_) => http.Response('', 503));

      await expectLater(
        client.getJson('/api/me'),
        throwsFailure(ApiFailure.unavailable),
      );
    });

    test('Reports invalid response bodies', () async {
      for (final body in ['not-json', '[]']) {
        final client = createClient((_) => http.Response(body, 200));

        await expectLater(
          client.getJson('/api/me'),
          throwsFailure(ApiFailure.unavailable),
        );
      }
    });

    test('Reads a list and refuses any other body', () async {
      final list = createClient((_) => http.Response('[1,2]', 200));
      expect(await list.getJsonList('/api/items'), [1, 2]);

      final object = createClient((_) => http.Response('{}', 200));
      await expectLater(
        object.getJsonList('/api/items'),
        throwsFailure(ApiFailure.unavailable),
      );
    });

    test('Sends a command without a body', () async {
      final client = createClient((_) => http.Response('{"ok":true}', 200));

      expect(await client.postEmpty('/api/command'), {'ok': true});
      expect(requests.single.method, 'POST');
      expect(requests.single.body, isEmpty);
      expect(requests.single.headers.containsKey('Content-Type'), isFalse);
    });

    test('Reports an unreachable Gateway', () async {
      final client = createClient(
        (_) => throw http.ClientException('Connection refused'),
      );

      await expectLater(
        client.getJson('/api/me'),
        throwsFailure(ApiFailure.network),
      );
    });

    test('Reports a timeout', () async {
      final client = createClient(
        (_) => Completer<http.Response>().future,
        timeout: const Duration(milliseconds: 10),
      );

      await expectLater(
        client.getJson('/api/me'),
        throwsFailure(ApiFailure.network),
      );
    });
  });
}
