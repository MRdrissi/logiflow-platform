import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

/// Identity and session of the signed-in user. Owns its scrolling.
class AccountPanel extends StatelessWidget {
  final Widget profileCard;
  final String roleLabel;
  final int refreshCount;
  final VoidCallback onRefresh;
  final VoidCallback onSignOut;

  const AccountPanel({
    super.key,
    required this.profileCard,
    required this.roleLabel,
    required this.refreshCount,
    required this.onRefresh,
    required this.onSignOut,
  });

  @override
  Widget build(BuildContext context) {
    return SingleChildScrollView(
      padding: const EdgeInsets.all(24),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            'Your account',
            style: Theme.of(context).textTheme.headlineMedium,
          ),
          const SizedBox(height: 24),
          profileCard,
          const SizedBox(height: 16),
          Card(
            child: Column(
              children: [
                ListTile(
                  leading: const Icon(LucideIcons.userRound),
                  title: const Text('Role'),
                  subtitle: Text(roleLabel),
                ),
                const Divider(height: 1),
                const ListTile(
                  leading: Icon(LucideIcons.shieldCheck),
                  title: Text('Session active'),
                ),
                const Divider(height: 1),
                ListTile(
                  leading: const Icon(LucideIcons.refreshCw),
                  title: const Text('Token renewals'),
                  trailing: Text('$refreshCount'),
                ),
              ],
            ),
          ),
          const SizedBox(height: 24),
          OutlinedButton.icon(
            onPressed: onRefresh,
            icon: const Icon(LucideIcons.refreshCw),
            label: const Text('Refresh session'),
          ),
          const SizedBox(height: 12),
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
