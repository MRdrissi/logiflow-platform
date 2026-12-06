import 'package:flutter/foundation.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:oidc_core/oidc_core.dart';
import 'package:oidc_default_store/oidc_default_store.dart';

class SessionStore extends OidcDefaultStore {
  final FlutterSecureStorage _storage = const FlutterSecureStorage(
    webOptions: WebOptions(useSessionStorage: true),
  );

  bool _requiresSecureStorage(OidcStoreNamespace namespace) {
    return namespace == OidcStoreNamespace.secureTokens ||
        (!kIsWeb &&
            (namespace == OidcStoreNamespace.state ||
                namespace == OidcStoreNamespace.stateResponse));
  }

  String _prefix(OidcStoreNamespace namespace, String? managerId) {
    return ['logiflow', ?managerId, namespace.value, ''].join('.');
  }

  @override
  Future<Set<String>> getAllKeys(
    OidcStoreNamespace namespace, {
    String? managerId,
  }) async {
    if (!_requiresSecureStorage(namespace)) {
      return super.getAllKeys(namespace, managerId: managerId);
    }

    final prefix = _prefix(namespace, managerId);
    final values = await _storage.readAll();

    return values.keys
        .where((key) => key.startsWith(prefix))
        .map((key) => key.substring(prefix.length))
        .toSet();
  }

  @override
  Future<Map<String, String>> getMany(
    OidcStoreNamespace namespace, {
    required Set<String> keys,
    String? managerId,
  }) async {
    if (!_requiresSecureStorage(namespace)) {
      return super.getMany(namespace, keys: keys, managerId: managerId);
    }

    final prefix = _prefix(namespace, managerId);
    final result = <String, String>{};

    for (final key in keys) {
      final value = await _storage.read(key: '$prefix$key');

      if (value != null) {
        result[key] = value;
      }
    }

    return result;
  }

  @override
  Future<void> setMany(
    OidcStoreNamespace namespace, {
    required Map<String, String> values,
    String? managerId,
  }) async {
    if (!_requiresSecureStorage(namespace)) {
      return super.setMany(namespace, values: values, managerId: managerId);
    }

    final prefix = _prefix(namespace, managerId);

    for (final entry in values.entries) {
      await _storage.write(key: '$prefix${entry.key}', value: entry.value);
    }
  }

  @override
  Future<void> removeMany(
    OidcStoreNamespace namespace, {
    required Set<String> keys,
    String? managerId,
  }) async {
    if (!_requiresSecureStorage(namespace)) {
      return super.removeMany(namespace, keys: keys, managerId: managerId);
    }

    final prefix = _prefix(namespace, managerId);

    for (final key in keys) {
      await _storage.delete(key: '$prefix$key');
    }
  }
}
