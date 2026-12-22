import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;

import '../config/app_config.dart';

enum ApiFailure { network, unauthorized, forbidden, unavailable }

class ApiException implements Exception {
  final ApiFailure failure;

  const ApiException(this.failure);

  String get message => switch (failure) {
    ApiFailure.network =>
      'Unable to reach the server. Check your connection and try again.',
    ApiFailure.unauthorized =>
      'Your session could not be verified. Please try again or sign in again.',
    ApiFailure.forbidden =>
      'Access denied. Your account cannot access this information.',
    ApiFailure.unavailable =>
      'Service temporarily unavailable. Please try again later.',
  };

  @override
  String toString() => 'ApiException: ${failure.name}';
}

/// Sends authenticated requests to the API Gateway.
class ApiClient {
  final http.Client _client;
  final String? Function() _accessToken;
  final Future<String?> Function() _renewAccessToken;
  final Duration _timeout;

  ApiClient({
    required this._client,
    required this._accessToken,
    required this._renewAccessToken,
    this._timeout = const Duration(seconds: 10),
  });

  Future<Map<String, dynamic>> getJson(String path) async {
    final token = _accessToken();
    var response = token == null ? null : await _get(path, token);

    // Renew the token and retry once only, to avoid request loops.
    if (response == null || response.statusCode == 401) {
      final renewedToken = await _renewAccessToken();

      if (renewedToken == null) {
        throw const ApiException(ApiFailure.unauthorized);
      }

      response = await _get(path, renewedToken);
    }

    return switch (response.statusCode) {
      200 => _decode(response),
      401 => throw const ApiException(ApiFailure.unauthorized),
      403 => throw const ApiException(ApiFailure.forbidden),
      _ => throw const ApiException(ApiFailure.unavailable),
    };
  }

  Future<http.Response> _get(String path, String token) async {
    try {
      return await _client
          .get(
            Uri.parse('${AppConfig.apiBaseUrl}$path'),
            headers: {
              'Accept': 'application/json',
              'Authorization': 'Bearer $token',
            },
          )
          .timeout(_timeout);
    } on Exception {
      // Browsers report an unreachable Gateway and a CORS rejection identically.
      throw const ApiException(ApiFailure.network);
    }
  }

  Map<String, dynamic> _decode(http.Response response) {
    try {
      final body = jsonDecode(utf8.decode(response.bodyBytes));

      if (body is Map<String, dynamic>) {
        return body;
      }
    } on FormatException {
      // Handled below, like any other unexpected body.
    }

    throw const ApiException(ApiFailure.unavailable);
  }

  void close() => _client.close();
}
