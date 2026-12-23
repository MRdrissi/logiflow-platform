import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../widgets/auth_layout.dart';

class AccessDeniedScreen extends StatelessWidget {
  final VoidCallback onSignOut;

  const AccessDeniedScreen({super.key, required this.onSignOut});

  @override
  Widget build(BuildContext context) {
    return AuthLayout(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Icon(
            LucideIcons.shieldX,
            size: 80,
            color: Theme.of(context).colorScheme.error,
          ),
          const SizedBox(height: 24),
          Text(
            'Access denied',
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.headlineMedium,
          ),
          const SizedBox(height: 16),
          const Text(
            'Your account is not authorized to access '
            'the LogiFlow mobile application.',
            textAlign: TextAlign.center,
          ),
          const SizedBox(height: 32),
          FilledButton.icon(
            onPressed: onSignOut,
            icon: const Icon(LucideIcons.logOut),
            label: const Text('Sign out'),
          ),
        ],
      ),
    );
  }
}
