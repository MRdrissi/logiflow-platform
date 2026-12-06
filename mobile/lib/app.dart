import 'package:flutter/material.dart';

import 'core/config/app_config.dart';
import 'core/theme/app_theme.dart';
import 'features/auth/presentation/screens/welcome_screen.dart';

class LogiFlowApp extends StatelessWidget {
  final Future<void> Function()? onSignIn;

  const LogiFlowApp({super.key, this.onSignIn});

  static Future<void> _signInNotConfigured() async {
    throw UnsupportedError('OIDC authentication is not implemented yet.');
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: AppConfig.appName,
      debugShowCheckedModeBanner: false,
      theme: AppTheme.light,
      home: WelcomeScreen(onSignIn: onSignIn ?? _signInNotConfigured),
    );
  }
}
