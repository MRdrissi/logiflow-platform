import 'dart:async';

import 'package:flutter/material.dart';

import 'core/config/app_config.dart';
import 'core/theme/app_theme.dart';

import 'features/auth/data/services/oidc_service.dart';
import 'features/auth/presentation/controllers/session_controller.dart';

import 'features/auth/presentation/screens/welcome_screen.dart';
import 'features/auth/presentation/screens/login_screen.dart';
import 'features/auth/presentation/screens/loading_screen.dart';
import 'features/auth/presentation/screens/error_screen.dart';
import 'features/auth/presentation/screens/session_screen.dart';

class LogiFlowApp extends StatefulWidget {
  final OidcService Function() createService;

  const LogiFlowApp({super.key, this.createService = OidcService.new});

  @override
  State<LogiFlowApp> createState() => _LogiFlowAppState();
}

class _LogiFlowAppState extends State<LogiFlowApp> {
  late final SessionController _controller;

  @override
  void initState() {
    super.initState();

    _controller = SessionController(widget.createService);

    unawaited(_controller.initialize());
  }

  @override
  void dispose() {
    _controller.dispose();

    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: AppConfig.appName,
      debugShowCheckedModeBanner: false,
      theme: AppTheme.light,
      home: ListenableBuilder(
        listenable: _controller,
        builder: (context, child) {
          return switch (_controller.status) {
            SessionStatus.loading => LoadingScreen(
              message: _controller.message,
            ),

            SessionStatus.signedOut =>
              _controller.showLogin
                  ? LoginScreen(
                      onSignIn: _controller.signIn,
                      onBack: _controller.openWelcome,
                    )
                  : WelcomeScreen(onContinue: _controller.openLogin),

            SessionStatus.signedIn => SessionScreen(
              refreshCount: _controller.refreshCount,
              onRefresh: _controller.refresh,
              onSignOut: _controller.signOut,
            ),

            SessionStatus.failure => ErrorScreen(
              message: _controller.message,
              onRetry: _controller.retry,
            ),
          };
        },
      ),
    );
  }
}
