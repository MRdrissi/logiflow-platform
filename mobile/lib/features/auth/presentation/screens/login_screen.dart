import 'package:flutter/material.dart';

import '../widgets/auth_layout.dart';

class LoginScreen extends StatelessWidget {
  final VoidCallback onSignIn;
  final VoidCallback onBack;

  const LoginScreen({super.key, required this.onSignIn, required this.onBack});

  @override
  Widget build(BuildContext context) {
    return AuthLayout(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Align(
            alignment: Alignment.centerLeft,
            child: IconButton(
              onPressed: onBack,
              tooltip: 'Back',
              icon: const Icon(Icons.arrow_back),
            ),
          ),
          const SizedBox(height: 16),
          Icon(
            Icons.account_circle_outlined,
            size: 80,
            color: Theme.of(context).colorScheme.primary,
          ),
          const SizedBox(height: 24),
          Text(
            'Welcome back',
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.headlineMedium,
          ),
          const SizedBox(height: 12),
          const Text('Sign in to your account', textAlign: TextAlign.center),
          const SizedBox(height: 32),
          FilledButton(
            onPressed: onSignIn,
            child: const Text('Sign in securely'),
          ),
          const SizedBox(height: 16),
          const Text(
            'Secure LogiFlow authentication',
            textAlign: TextAlign.center,
          ),
        ],
      ),
    );
  }
}
