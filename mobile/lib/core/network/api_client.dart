import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;

import '../config/app_config.dart';

enum ApiFailure { network, unauthorized, forbidden, unavailable }

class ApiException implements Exception {
  final ApiFailure failure;
  final int? statusCode;
  final String? code;

  const ApiException(this.failure, {this.statusCode, this.code});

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

  Future<Map<String, dynamic>> getJson(
    String path, {
    Map<String, dynamic>? query,
  }) {
    final uri = Uri.parse('${AppConfig.apiBaseUrl}$path');
    return _request(query == null ? uri : uri.replace(queryParameters: query));
  }

  Future<List<dynamic>> getJsonList(String path) =>
      _request(Uri.parse('${AppConfig.apiBaseUrl}$path'));

  Future<Map<String, dynamic>> postJson(
    String path,
    Map<String, dynamic> body, {
    String? idempotencyKey,
    int expectedStatus = 200,
  }) => _request(
    Uri.parse('${AppConfig.apiBaseUrl}$path'),
    method: 'POST',
    body: jsonEncode(body),
    idempotencyKey: idempotencyKey,
    expectedStatus: expectedStatus,
  );

  /// Sends a command that takes no body.
  Future<Map<String, dynamic>> postEmpty(String path) =>
      _request(Uri.parse('${AppConfig.apiBaseUrl}$path'), method: 'POST');

  Future<T> _request<T extends Object>(
    Uri uri, {
    String method = 'GET',
    String? body,
    String? idempotencyKey,
    int expectedStatus = 200,
  }) async {
    // Freeze the body and command key before the first attempt.
    Future<http.Response> send(String token) async {
      final headers = {
        'Accept': 'application/json',
        'Authorization': 'Bearer $token',
        if (body != null) 'Content-Type': 'application/json; charset=utf-8',
        'Idempotency-Key': ?idempotencyKey,
      };
      try {
        final result = method == 'GET'
            ? _client.get(uri, headers: headers)
            : _client.post(uri, headers: headers, body: body);
        return await result.timeout(_timeout);
      } on Exception {
        throw const ApiException(ApiFailure.network);
      }
    }

    final token = _accessToken();
    var response = token == null || token.trim().isEmpty
        ? null
        : await send(token);
    if (response == null || response.statusCode == 401) {
      final renewed = await _renewAccessToken();
      if (renewed == null || renewed.trim().isEmpty) {
        throw const ApiException(ApiFailure.unauthorized, statusCode: 401);
      }
      response = await send(renewed);
    }

    final status = response.statusCode;
    if (status == 401 || status == 403) {
      throw ApiException(
        status == 401 ? ApiFailure.unauthorized : ApiFailure.forbidden,
        statusCode: status,
      );
    }

    final json = _decode(response);
    if (status == expectedStatus && json is T) return json;
    // Keep the machine-readable code only. Never surface raw Gateway output.
    final code = json is Map<String, dynamic> ? json['code'] : null;
    throw ApiException(
      ApiFailure.unavailable,
      statusCode: status,
      code: status >= 400 && code is String ? code : null,
    );
  }

  Object? _decode(http.Response response) {
    try {
      return jsonDecode(utf8.decode(response.bodyBytes));
    } on FormatException {
      // A proxy may also return HTML or an empty body.
      return null;
    }
  }

  void close() => _client.close();
}
