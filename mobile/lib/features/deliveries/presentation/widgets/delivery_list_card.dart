import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../domain/delivery.dart';

/// The list owns expansion by delivery ID so a reordered row never inherits
/// the state of the delivery that used to occupy its position.
class DeliveryListCard extends StatelessWidget {
  final Delivery delivery;
  final bool expanded;
  final VoidCallback onToggle;
  final ValueChanged<Delivery>? onViewDelivery;

  const DeliveryListCard({
    super.key,
    required this.delivery,
    required this.expanded,
    required this.onToggle,
    required this.onViewDelivery,
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final reference = delivery.reference.trim();
    final (status, statusColor) = switch (delivery.status) {
      DeliveryStatus.requested => (
        'Pending',
        theme.brightness == Brightness.light
            ? const Color(0xFFA64400)
            : const Color(0xFFFFBD88),
      ),
      DeliveryStatus.scheduled => ('Scheduled', colors.primary),
      DeliveryStatus.pickingUp => ('Picking up', colors.primary),
      DeliveryStatus.inTransit => ('In transit', colors.primary),
      DeliveryStatus.delivered => ('Delivered', AppTheme.success),
      DeliveryStatus.failed => ('Failed', colors.error),
      DeliveryStatus.cancelled => ('Cancelled', colors.onSurfaceVariant),
    };
    final view = onViewDelivery;
    final cents = delivery.price?.centimes;
    final price = cents == null
        ? 'Not available'
        : '${cents ~/ 100}.${(cents % 100).toString().padLeft(2, '0')} MAD';

    return Card.outlined(
      color: colors.surface,
      margin: EdgeInsets.zero,
      clipBehavior: Clip.antiAlias,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(
            button: true,
            expanded: expanded,
            hint: expanded ? 'Collapse delivery' : 'Expand delivery',
            child: InkWell(
              onTap: onToggle,
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 10,
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    ConstrainedBox(
                      constraints: BoxConstraints(
                        minHeight: expanded ? 28 : 24,
                      ),
                      child: Row(
                        children: [
                          Expanded(
                            child: Wrap(
                              alignment: WrapAlignment.spaceBetween,
                              crossAxisAlignment: WrapCrossAlignment.center,
                              spacing: 8,
                              runSpacing: 3,
                              children: [
                                Text(
                                  reference.isEmpty
                                      ? 'Reference unavailable'
                                      : reference,
                                  style: theme.textTheme.titleSmall?.copyWith(
                                    fontWeight: FontWeight.w700,
                                  ),
                                ),
                                Text(
                                  status,
                                  style: theme.textTheme.labelLarge?.copyWith(
                                    color: statusColor,
                                    fontWeight: FontWeight.w600,
                                  ),
                                ),
                              ],
                            ),
                          ),
                          const SizedBox(width: 8),
                          Icon(
                            expanded
                                ? LucideIcons.chevronDown
                                : LucideIcons.chevronRight,
                            size: 18,
                            color: colors.primary,
                          ),
                        ],
                      ),
                    ),
                    if (!expanded) ...[
                      const SizedBox(height: 3),
                      Text(
                        _route(delivery),
                        style: theme.textTheme.bodyMedium,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                      ),
                      const SizedBox(height: 4),
                      Row(
                        children: [
                          Icon(
                            LucideIcons.calendar,
                            size: 15,
                            color: colors.primary,
                          ),
                          const SizedBox(width: 6),
                          Expanded(
                            child: Text(
                              _schedule(context, delivery.pickup),
                              style: theme.textTheme.bodySmall?.copyWith(
                                color: colors.onSurfaceVariant,
                              ),
                            ),
                          ),
                        ],
                      ),
                    ],
                  ],
                ),
              ),
            ),
          ),
          if (expanded)
            Padding(
              padding: const EdgeInsets.fromLTRB(14, 0, 14, 12),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  const Divider(height: 1),
                  const SizedBox(height: 12),
                  _Stop(point: delivery.pickup, pickup: true),
                  _Stop(point: delivery.destination, pickup: false),
                  const Divider(height: 22),
                  Wrap(
                    alignment: WrapAlignment.spaceBetween,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    spacing: 8,
                    children: [
                      Text('Delivery price', style: theme.textTheme.bodyMedium),
                      Text(
                        price,
                        style: theme.textTheme.titleMedium?.copyWith(
                          color: colors.primary,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 10),
                  FilledButton.tonal(
                    onPressed: view == null ? null : () => view(delivery),
                    style: FilledButton.styleFrom(
                      minimumSize: const Size(0, 48),
                      backgroundColor: colors.primaryContainer,
                      foregroundColor: colors.onPrimaryContainer,
                    ),
                    child: const Text(
                      'View delivery',
                      textAlign: TextAlign.center,
                    ),
                  ),
                ],
              ),
            ),
        ],
      ),
    );
  }
}

String _address(RecordedPoint? point, {bool short = false}) {
  final street = point?.address?.street.trim() ?? '';
  final city = point?.address?.city.trim() ?? '';
  if (short && city.isNotEmpty) return city;
  if (street.isEmpty && city.isEmpty) return 'Address unavailable';
  if (street.isEmpty || street.toLowerCase() == city.toLowerCase()) return city;
  return city.isEmpty ? street : '$street, $city';
}

String _route(Delivery delivery) {
  final from = _address(delivery.pickup, short: true);
  final to = _address(delivery.destination, short: true);
  if (from.toLowerCase() == to.toLowerCase()) {
    return '${_address(delivery.pickup)} → ${_address(delivery.destination)}';
  }
  return '$from → $to';
}

String _schedule(BuildContext context, RecordedPoint? point) {
  final window = point?.timeWindow;
  if (window == null) return 'Time unavailable';
  final center = window.startAt.add(const Duration(minutes: 15)).toLocal();
  final local = MaterialLocalizations.of(context);
  final time = local.formatTimeOfDay(
    TimeOfDay.fromDateTime(center),
    alwaysUse24HourFormat: true,
  );
  return '${local.formatShortDate(center)} · $time ± 15 min';
}

class _Stop extends StatelessWidget {
  final RecordedPoint? point;
  final bool pickup;

  const _Stop({required this.point, required this.pickup});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return Stack(
      children: [
        if (pickup)
          PositionedDirectional(
            start: 9,
            top: 22,
            bottom: 2,
            width: 1,
            child: ColoredBox(color: colors.outlineVariant),
          ),
        Padding(
          padding: EdgeInsets.only(bottom: pickup ? 12 : 0),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Icon(
                pickup ? LucideIcons.circleDot : LucideIcons.mapPin,
                size: 19,
                color: colors.primary,
                semanticLabel: pickup ? 'Pickup' : 'Drop-off',
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: 2,
                  children: [
                    Text(_address(point), style: theme.textTheme.titleSmall),
                    Text(
                      _schedule(context, point),
                      style: theme.textTheme.bodySmall?.copyWith(
                        color: colors.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }
}
