import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:oidc/oidc.dart';

import '../../../../core/network/api_client.dart';
import '../../data/services/oidc_service.dart';
import '../../domain/authorization/role_guard.dart';

enum SessionStatus { loading, signedOut, signedIn, failure }

class SessionController extends ChangeNotifier {
  SessionController(this._createService);

  final OidcService Function() _createService;

  OidcService? _service;
  StreamSubscription<OidcUser?>? _userSubscription;
  StreamSubscription<OidcEvent>? _eventSubscription;

  SessionStatus _status = SessionStatus.loading;

  bool _busy = false;
  bool _disposed = false;
  bool _showLogin = false;
  bool _terminalFailure = false;

  String _message = 'Restoring your session...';
  String? _previousAccessToken;
  Future<String?>? _renewal;

  int _refreshCount = 0;

  Future<void> Function()? _retry;

  SessionStatus get status => _status;
  String get message => _message;
  bool get showLogin => _showLogin;
  int get refreshCount => _refreshCount;

  OidcUser? get currentUser => _service?.currentUser;

  String? get accessToken =>
      _status == SessionStatus.signedIn ? _service?.accessToken : null;

  /// Without network, the token can expire while the session stays open: the
  /// role comes from the last one. The server still checks every request.
  MobileRole get role => RoleGuard.resolve(
    _status == SessionStatus.signedIn ? _previousAccessToken : null,
  );

  Future<void> initialize() => _run(
    action: () async {
      await _userSubscription?.cancel();
      await _eventSubscription?.cancel();

      final previousService = _service;
      _service = null;

      await previousService?.dispose();

      final service = _createService();
      _service = service;

      _userSubscription = service.userChanges().listen((_) {
        if (!_busy && !_disposed && !_terminalFailure) {
          _syncSession();
          notifyListeners();
        }
      });

      _eventSubscription = service.events().listen(_onEvent);

      await service.initialize();
    },
    loadingMessage: 'Restoring your session...',
    errorMessage: 'Unable to initialize authentication.',
    retry: initialize,
  );

  void openLogin() {
    _showLogin = true;
    notifyListeners();
  }

  void openWelcome() {
    _showLogin = false;
    notifyListeners();
  }

  Future<void> signIn() => _run(
    action: () => _service!.signIn(),
    loadingMessage: 'Signing in...',
    errorMessage: 'Unable to sign in. Please try again.',
    retry: signIn,
  );

  Future<void> refresh() => _run(
    action: () => _service!.refresh(),
    loadingMessage: 'Refreshing your session...',
    errorMessage: 'Unable to refresh your session.',
    retry: refresh,
  );

  /// Renews the access token without leaving the current screen.
  ///
  /// Returns null when renewal is refused. An ended Keycloak session is
  /// handled by [_onEvent], which returns the user to the login screen.
  /// Throws a network failure when Keycloak cannot be reached.
  Future<String?> renewAccessToken() async {
    if (_busy || _disposed || _status != SessionStatus.signedIn) return null;

    // Several requests can find the same expired token.
    final renewal = _renewal ??= _renew();
    try {
      return await renewal;
    } finally {
      _renewal = null;
    }
  }

  Future<String?> _renew() async {
    try {
      await _service!.refresh();

      return accessToken;
    } catch (error) {
      if (_isRefused(error)) return null;
      throw const ApiException(ApiFailure.network);
    }
  }

  static bool _isRefused(Object error) =>
      switch (OidcOfflineAuthErrorHandler.categorizeError(error)) {
        OfflineAuthErrorType.authenticationError ||
        OfflineAuthErrorType.clientError => true,
        _ => false,
      };

  Future<void> signOut() => _run(
    action: () => _service!.signOut(),
    loadingMessage: 'Signing out...',
    errorMessage: 'Unable to complete sign-out.',
    retry: signOut,
  );

  void _syncSession() {
    final service = _service;
    final token = service?.accessToken;

    if (service != null && service.isAuthenticated && token != null) {
      if (_previousAccessToken != null && _previousAccessToken != token) {
        _refreshCount++;
      }

      _previousAccessToken = token;
      _status = SessionStatus.signedIn;
      _showLogin = false;
    } else if (service?.currentUser != null && _previousAccessToken != null) {
      // Expired without network: the next request renews it.
      _status = SessionStatus.signedIn;
    } else if (service?.currentUser != null) {
      _setFailure('Your session requires renewal.', refresh);
    } else {
      _previousAccessToken = null;
      _refreshCount = 0;
      _status = SessionStatus.signedOut;
    }
  }

  void _onEvent(OidcEvent event) {
    if (_disposed) return;

    // A temporary failure keeps the screen open: what was already loaded stays
    // readable, and the next request tries again.
    if (event is OidcTokenRefreshFailedEvent &&
        event.kind == OidcTokenRefreshFailureKind.terminal) {
      _terminalFailure = true;

      if (!_busy) {
        unawaited(_expireSession());
      }
    }
  }

  Future<void> _expireSession() => _run(
    action: () async {},
    loadingMessage: 'Clearing expired session...',
    errorMessage: 'Unable to clear your session.',
    retry: _expireSession,
  );

  Future<void> _run({
    required Future<void> Function() action,
    required String loadingMessage,
    required String errorMessage,
    required Future<void> Function() retry,
  }) async {
    if (_busy || _disposed) return;

    _busy = true;
    _status = SessionStatus.loading;
    _message = loadingMessage;

    notifyListeners();

    Object? failure;

    try {
      await action();
    } catch (error) {
      failure = error;
    }

    if (!_disposed) {
      if (_terminalFailure || failure is OidcInteractionRequiredException) {
        _terminalFailure = true;

        try {
          await _service!.clearSession();

          _terminalFailure = false;
          _showLogin = true;

          _syncSession();
        } catch (_) {
          _setFailure('Unable to clear your session.', _expireSession);
        }
      } else if (failure != null) {
        _setFailure(errorMessage, retry);
      } else {
        _syncSession();
      }
    }

    _busy = false;

    if (!_disposed) {
      notifyListeners();
    }
  }

  void _setFailure(String message, Future<void> Function() retry) {
    _status = SessionStatus.failure;
    _message = message;
    _retry = retry;
  }

  void retry() {
    final action = _retry;

    if (action != null) {
      unawaited(action());
    }
  }

  @override
  void dispose() {
    _disposed = true;

    unawaited(_userSubscription?.cancel());
    unawaited(_eventSubscription?.cancel());
    unawaited(_service?.dispose());

    super.dispose();
  }
}
