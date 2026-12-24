import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/widgets/workspace_shell.dart';

import '../../../deliveries/data/delivery_repository.dart';
import '../../../deliveries/presentation/screens/new_delivery_screen.dart';
import '../../../deliveries/presentation/screens/quote_preview.dart';

class ClientHomeScreen extends StatelessWidget {
  final DeliveryRepository deliveries;
  final Widget profileCard;
  final int refreshCount;
  final VoidCallback onRefresh;
  final VoidCallback onSignOut;

  const ClientHomeScreen({
    super.key,
    required this.deliveries,
    required this.profileCard,
    required this.refreshCount,
    required this.onRefresh,
    required this.onSignOut,
  });

  @override
  Widget build(BuildContext context) {
    return WorkspaceShell(
      title: 'Client Dashboard',

      homeAction: FilledButton.icon(
        icon: const Icon(LucideIcons.plus),
        label: const Text('Create delivery'),

        onPressed: () => Navigator.of(context).push<void>(
          MaterialPageRoute<void>(
            builder: (_) =>
                NewDeliveryScreen(deliveries: deliveries, review: previewQuote),
          ),
        ),
      ),

      description: 'Manage and track your deliveries.',
      roleLabel: 'CLIENT',
      activityLabel: 'Deliveries',
      activityTitle: 'My deliveries',
      activityDescription: 'View your delivery workspace.',
      activityIcon: LucideIcons.package,

      profileCard: profileCard,
      refreshCount: refreshCount,
      onRefresh: onRefresh,
      onSignOut: onSignOut,
    );
  }
}
