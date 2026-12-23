import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/widgets/workspace_shell.dart';

class DriverHomeScreen extends StatelessWidget {
  final Widget profileCard;
  final int refreshCount;
  final VoidCallback onRefresh;
  final VoidCallback onSignOut;

  const DriverHomeScreen({
    super.key,
    required this.profileCard,
    required this.refreshCount,
    required this.onRefresh,
    required this.onSignOut,
  });

  @override
  Widget build(BuildContext context) {
    return WorkspaceShell(
      title: 'Driver Dashboard',
      description: 'Manage your assigned deliveries.',
      roleLabel: 'DRIVER',
      activityLabel: 'Tasks',
      activityTitle: 'Assigned deliveries',
      activityDescription: 'View your delivery assignments.',
      activityIcon: LucideIcons.truck,
      profileCard: profileCard,
      refreshCount: refreshCount,
      onRefresh: onRefresh,
      onSignOut: onSignOut,
    );
  }
}
