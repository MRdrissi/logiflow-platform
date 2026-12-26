import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/widgets/workspace_shell.dart';
import '../../../deliveries/data/delivery_repository.dart';
import '../../../deliveries/domain/delivery.dart';
import '../../../deliveries/presentation/screens/delivery_detail_screen.dart';
import '../../../deliveries/presentation/screens/my_deliveries_screen.dart';
import '../../../deliveries/presentation/screens/new_delivery_screen.dart';
import '../../../deliveries/presentation/widgets/delivery_confirmed_dialog.dart';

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

  Future<void> _createDelivery(BuildContext context) async {
    if (ModalRoute.of(context)?.isCurrent != true) return;
    final delivery = await Navigator.of(context).push<Delivery>(
      MaterialPageRoute<Delivery>(
        builder: (_) => NewDeliveryScreen(deliveries: deliveries),
      ),
    );
    if (!context.mounted || delivery == null) return;

    // The form has already returned. Back from details leads to Home.
    final action = await DeliveryConfirmedDialog.show(
      context,
      delivery: delivery,
    );
    if (!context.mounted || action != DeliveryConfirmedAction.viewDelivery) {
      return;
    }
    await _viewDelivery(context, delivery);
  }

  Future<void> _viewDelivery(BuildContext context, Delivery delivery) async {
    if (ModalRoute.of(context)?.isCurrent != true) return;
    await Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (_) => DeliveryDetailScreen(delivery: delivery),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return WorkspaceShell(
      title: 'Client Dashboard',
      homeAction: FilledButton.icon(
        icon: const Icon(LucideIcons.plus),
        label: const Text('Create delivery'),
        onPressed: () => _createDelivery(context),
      ),
      description: 'Manage and track your deliveries.',
      roleLabel: 'CLIENT',
      activityLabel: 'Deliveries',
      activityTitle: 'My deliveries',
      activityDescription: 'View your delivery workspace.',
      activityIcon: LucideIcons.package,
      activityBody: MyDeliveriesScreen(
        deliveries: deliveries,
        onViewDelivery: (delivery) => _viewDelivery(context, delivery),
      ),
      profileCard: profileCard,
      refreshCount: refreshCount,
      onRefresh: onRefresh,
      onSignOut: onSignOut,
    );
  }
}
