import 'package:flutter/material.dart';

import '../../../../core/config/app_config.dart';
import '../widgets/auth_layout.dart';
import 'login_screen.dart';

class WelcomeScreen extends StatelessWidget {
  final Future<void> Function() onSignIn;

  const WelcomeScreen({super.key, required this.onSignIn});

  @override
  Widget build(BuildContext context) {
    return AuthLayout(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Icon(
            Icons.local_shipping_outlined,
            size: 96,
            color: Theme.of(context).colorScheme.primary,
          ),
          const SizedBox(height: 24),
          Text(
            AppConfig.appName,
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.headlineLarge,
          ),
          const SizedBox(height: 12),
          const Text('Smart delivery management', textAlign: TextAlign.center),
          const SizedBox(height: 40),
          FilledButton(
            onPressed: () {
              Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => LoginScreen(onSignIn: onSignIn),
                ),
              );
            },
            child: const Text('Get started'),
          ),
        ],
      ),
    );
  }
}
