import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../data/delivery_repository.dart';
import '../../domain/delivery.dart';
import '../../domain/delivery_requests.dart';
import '../delivery_dashboard_controller.dart';
import 'delivery_list_card.dart';

/// CLI-01. The client workspace owns the controller and its initial refresh.
/// This widget owns its scroll view, so it needs a bounded height.
class DeliveryDashboard extends StatefulWidget {
  const DeliveryDashboard({
    super.key,
    required this.controller,
    required this.onCreateDelivery,
    required this.onViewDelivery,
    required this.onViewAll,
  });

  final DeliveryDashboardController controller;
  final Future<void> Function() onCreateDelivery;
  final Future<void> Function(Delivery delivery) onViewDelivery;
  final ValueChanged<DeliveryTab> onViewAll;

  @override
  State<DeliveryDashboard> createState() => _DeliveryDashboardState();
}

class _DeliveryDashboardState extends State<DeliveryDashboard> {
  String? _expandedId;
  bool _opening = false;

  @override
  void didUpdateWidget(DeliveryDashboard oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.controller != widget.controller) _expandedId = null;
  }

  Future<void> _open(Future<void> Function() action) async {
    if (_opening) return;
    setState(() => _opening = true);
    try {
      await action();
    } finally {
      if (mounted) setState(() => _opening = false);
    }
  }

  Future<void> _refresh() async {
    if (widget.controller.loading || _opening) return;
    await widget.controller.refresh();
  }

  @override
  Widget build(BuildContext context) {
    final model = widget.controller;
    final theme = Theme.of(context);
    return ListenableBuilder(
      listenable: model,
      builder: (context, _) {
        final failure = model.active.failure;
        final accessLost =
            failure == DeliveryFailure.unauthorized ||
            failure == DeliveryFailure.forbidden;
        return RefreshIndicator(
          onRefresh: _refresh,
          child: SingleChildScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Row(
                  children: [
                    Expanded(
                      child: Semantics(
                        header: true,
                        child: Text(
                          'Client Dashboard',
                          style: theme.textTheme.headlineSmall?.copyWith(
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                      ),
                    ),
                    IconButton(
                      tooltip: 'Refresh deliveries',
                      onPressed: model.loading || _opening ? null : _refresh,
                      icon: const Icon(LucideIcons.refreshCw, size: 20),
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                if (accessLost)
                  _Message(
                    message: failure == DeliveryFailure.unauthorized
                        ? 'Your session has expired. Please sign in again.'
                        : 'You cannot access these deliveries.',
                    isError: true,
                    onRetry: model.retryFailed,
                  )
                else ...[
                  _CreateCard(
                    onPressed: _opening
                        ? null
                        : () => _open(widget.onCreateDelivery),
                  ),
                  const SizedBox(height: 12),
                  _section(context, DeliveryTab.active, model.active),
                  const SizedBox(height: 12),
                  _section(context, DeliveryTab.history, model.history),
                ],
              ],
            ),
          ),
        );
      },
    );
  }

  Widget _section(
    BuildContext context,
    DeliveryTab tab,
    DashboardSection data,
  ) {
    final active = tab == DeliveryTab.active;
    final title = active ? 'Active deliveries' : 'Recent deliveries';
    final theme = Theme.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          spacing: 8,
          children: [
            Semantics(
              header: true,
              child: Text(
                title,
                style: theme.textTheme.titleMedium?.copyWith(
                  fontWeight: FontWeight.bold,
                ),
              ),
            ),
            TextButton(
              key: ValueKey(tab),
              onPressed: _opening ? null : () => widget.onViewAll(tab),
              child: Text(
                'View all',
                semanticsLabel: active
                    ? 'View all active deliveries'
                    : 'View all past deliveries',
              ),
            ),
          ],
        ),
        if (data.loading)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 10),
            child: LinearProgressIndicator(semanticsLabel: 'Loading $title'),
          ),
        if (data.failure != null)
          _Message(
            message: data.items.isEmpty
                ? 'Could not load ${title.toLowerCase()}.'
                : 'Could not refresh ${title.toLowerCase()}. Showing saved results.',
            isError: true,
            onRetry: widget.controller.loading || _opening
                ? null
                : widget.controller.retryFailed,
          ),
        if (data.isEmpty)
          _Message(
            message: active ? 'No active deliveries' : 'No past deliveries',
          ),
        for (final item in data.items)
          Padding(
            key: ValueKey(item.id),
            padding: const EdgeInsets.only(top: 8),
            child: DeliveryListCard(
              delivery: item,
              expanded: _expandedId == item.id,
              onToggle: () => setState(() {
                _expandedId = _expandedId == item.id ? null : item.id;
              }),
              onViewDelivery: _opening
                  ? null
                  : (delivery) => _open(() => widget.onViewDelivery(delivery)),
            ),
          ),
      ],
    );
  }
}

class _CreateCard extends StatelessWidget {
  const _CreateCard({required this.onPressed});

  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return DecoratedBox(
      decoration: BoxDecoration(
        color: colors.primary,
        borderRadius: BorderRadius.circular(18),
      ),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        'New delivery',
                        style: theme.textTheme.titleLarge?.copyWith(
                          color: colors.onPrimary,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      const SizedBox(height: 4),
                      Text(
                        'Schedule your package delivery.',
                        style: theme.textTheme.bodyMedium?.copyWith(
                          color: colors.onPrimary,
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(width: 12),
                Icon(LucideIcons.package, size: 38, color: colors.onPrimary),
              ],
            ),
            const SizedBox(height: 16),
            FilledButton.icon(
              style: FilledButton.styleFrom(
                backgroundColor: colors.onPrimary,
                foregroundColor: colors.primary,
              ),
              onPressed: onPressed,
              icon: const Icon(LucideIcons.plus, size: 20),
              label: const Text('Create delivery', textAlign: TextAlign.center),
            ),
          ],
        ),
      ),
    );
  }
}

class _Message extends StatelessWidget {
  const _Message({required this.message, this.isError = false, this.onRetry});

  final String message;
  final bool isError;
  final VoidCallback? onRetry;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Semantics(
      liveRegion: true,
      child: Card.outlined(
        margin: const EdgeInsets.only(top: 8),
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: 8,
            children: [
              Text(
                message,
                style: TextStyle(
                  color: isError ? colors.error : colors.onSurfaceVariant,
                ),
              ),
              if (isError)
                OutlinedButton(onPressed: onRetry, child: const Text('Retry')),
            ],
          ),
        ),
      ),
    );
  }
}
