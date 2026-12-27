import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/widgets/workspace_shell.dart';
import '../../../deliveries/data/delivery_repository.dart';
import '../../../deliveries/domain/delivery.dart';
import '../../../deliveries/domain/delivery_requests.dart';
import '../../../deliveries/presentation/delivery_dashboard_controller.dart';
import '../../../deliveries/presentation/screens/cancel_delivery_screen.dart';
import '../../../deliveries/presentation/screens/cancellation_success_screen.dart';
import '../../../deliveries/presentation/screens/delivery_detail_screen.dart';
import '../../../deliveries/presentation/screens/my_deliveries_screen.dart';
import '../../../deliveries/presentation/screens/new_delivery_screen.dart';
import '../../../deliveries/presentation/widgets/delivery_confirmed_dialog.dart';
import '../../../deliveries/presentation/widgets/delivery_dashboard.dart';

class ClientHomeScreen extends StatefulWidget {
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
  State<ClientHomeScreen> createState() => _ClientHomeScreenState();
}

class _ClientHomeScreenState extends State<ClientHomeScreen> {
  late DeliveryDashboardController _dashboard;
  int _deliveryRevision = 0;

  @override
  void initState() {
    super.initState();
    _startDashboard();
  }

  void _startDashboard() {
    _dashboard = DeliveryDashboardController(widget.deliveries);
    unawaited(_dashboard.refresh());
  }

  @override
  void didUpdateWidget(ClientHomeScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.deliveries != widget.deliveries) {
      _dashboard.dispose();
      _startDashboard();
    }
  }

  @override
  void dispose() {
    _dashboard.dispose();
    super.dispose();
  }

  Future<void> _createDelivery(ValueChanged<DeliveryTab> openActivity) async {
    final dashboard = _dashboard;
    final repository = widget.deliveries;
    if (ModalRoute.of(context)?.isCurrent != true) return;
    final delivery = await Navigator.of(context).push<Delivery>(
      MaterialPageRoute<Delivery>(
        builder: (_) => NewDeliveryScreen(deliveries: repository),
      ),
    );
    if (!mounted || dashboard != _dashboard || delivery == null) return;

    // The form has already returned. Back from details leads to Home.
    final action = await DeliveryConfirmedDialog.show(
      context,
      delivery: delivery,
    );
    if (!mounted || dashboard != _dashboard) return;
    // A confirmed request affects the summary even on system Back.
    unawaited(dashboard.refresh());
    if (action == DeliveryConfirmedAction.viewDelivery) {
      await _viewDelivery(delivery, openActivity: openActivity);
    }
  }

  Future<void> _viewDelivery(
    Delivery delivery, {
    ValueChanged<DeliveryTab>? openActivity,
  }) async {
    if (ModalRoute.of(context)?.isCurrent != true) return;
    final dashboard = _dashboard;
    final repository = widget.deliveries;
    final destination = await Navigator.of(context)
        .push<CancellationSuccessAction>(
          MaterialPageRoute<CancellationSuccessAction>(
            builder: (detailContext) => DeliveryDetailScreen(
              deliveryId: delivery.id,
              deliveries: repository,
              onCancel: (current) async {
                final result = await CancelDeliveryScreen.open(
                  detailContext,
                  current,
                  deliveries: repository,
                );
                if (!mounted || dashboard != _dashboard || result == null) {
                  return false;
                }
                setState(() => _deliveryRevision++);
                unawaited(dashboard.refresh());
                final cancelled = result.cancelled;
                // A conflict or an uncertain result requires a fresh read only.
                if (cancelled == null) return true;
                if (!detailContext.mounted ||
                    ModalRoute.of(detailContext)?.isCurrent != true) {
                  return false;
                }

                // The form has already closed. System Back also returns to detail.
                final action = await Navigator.of(detailContext)
                    .push<CancellationSuccessAction>(
                      MaterialPageRoute<CancellationSuccessAction>(
                        builder: (_) =>
                            CancellationSuccessScreen(delivery: cancelled),
                      ),
                    );
                if (!mounted ||
                    dashboard != _dashboard ||
                    !detailContext.mounted ||
                    ModalRoute.of(detailContext)?.isCurrent != true) {
                  return false;
                }
                if (action == CancellationSuccessAction.myDeliveries) {
                  Navigator.of(detailContext).pop(action);
                  return false;
                }
                return true;
              },
            ),
          ),
        );
    if (!mounted || dashboard != _dashboard) return;
    if (destination == CancellationSuccessAction.myDeliveries) {
      // An existing list already refreshed in place, keeping its filters.
      openActivity?.call(DeliveryTab.all);
    }
  }

  @override
  Widget build(BuildContext context) {
    return WorkspaceShell<DeliveryTab>(
      title: 'Client Dashboard',
      homeBuilder: (openActivity) => DeliveryDashboard(
        controller: _dashboard,
        onCreateDelivery: () => _createDelivery(openActivity),
        onViewDelivery: (delivery) =>
            _viewDelivery(delivery, openActivity: openActivity),
        onViewAll: openActivity,
      ),
      onReturnHome: () => unawaited(_dashboard.refresh()),
      description: 'Manage and track your deliveries.',
      roleLabel: 'CLIENT',
      activityLabel: 'Deliveries',
      activityTitle: 'My deliveries',
      activityDescription: 'View your delivery workspace.',
      activityIcon: LucideIcons.package,
      activityBuilder: (initialTab) => MyDeliveriesScreen(
        deliveries: widget.deliveries,
        initialTab: initialTab ?? DeliveryTab.all,
        deliveryRevision: _deliveryRevision,
        onViewDelivery: _viewDelivery,
      ),
      profileCard: widget.profileCard,
      refreshCount: widget.refreshCount,
      onRefresh: widget.onRefresh,
      onSignOut: widget.onSignOut,
    );
  }
}
