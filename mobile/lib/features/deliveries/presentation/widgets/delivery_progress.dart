import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../domain/delivery.dart';

const _steps = ['Confirmed', 'Scheduled', 'Picked up', 'Delivered'];

/// A closed delivery no longer tells how far it went: its events do. Until
/// they are loaded, only the confirmation is certain.
int _completedSteps(Delivery delivery, List<DeliveryEvent> events) {
  bool recorded(String type) => events.any((event) => event.type == type);
  return switch (delivery.status) {
    DeliveryStatus.requested => 1,
    DeliveryStatus.scheduled || DeliveryStatus.pickingUp => 2,
    DeliveryStatus.inTransit => 3,
    DeliveryStatus.delivered => 4,
    DeliveryStatus.failed || DeliveryStatus.cancelled =>
      recorded('DeliveryCollected')
          ? 3
          : recorded('DeliveryAssigned')
          ? 2
          : 1,
  };
}

/// CLI-05. Only the completed steps are checked.
class DeliveryProgress extends StatelessWidget {
  const DeliveryProgress({
    super.key,
    required this.delivery,
    required this.events,
  });

  final Delivery delivery;
  final List<DeliveryEvent> events;

  @override
  Widget build(BuildContext context) {
    final completed = _completedSteps(delivery, events);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 12,
      children: [
        Semantics(
          container: true,
          label: 'Completed steps: ${_steps.take(completed).join(', ')}',
          excludeSemantics: true,
          child: Row(
            children: [
              for (var i = 0; i < _steps.length; i++)
                Expanded(
                  child: _Step(index: i, completed: completed),
                ),
            ],
          ),
        ),
        _StatusMessage(delivery),
      ],
    );
  }
}

class _Step extends StatelessWidget {
  const _Step({required this.index, required this.completed});

  final int index;
  final int completed;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final done = index < completed;
    final last = index == _steps.length - 1;
    Widget line({required bool visible, required bool done}) => Expanded(
      child: SizedBox(
        height: 2,
        child: visible
            ? ColoredBox(color: done ? AppTheme.success : colors.outlineVariant)
            : null,
      ),
    );
    return Column(
      spacing: 4,
      children: [
        Row(
          children: [
            line(visible: index > 0, done: done),
            CircleAvatar(
              radius: 14,
              backgroundColor: done
                  ? AppTheme.successContainer
                  : colors.surfaceContainerHighest,
              foregroundColor: done
                  ? AppTheme.success
                  : colors.onSurfaceVariant,
              child: done || last
                  ? Icon(done ? LucideIcons.check : LucideIcons.flag, size: 16)
                  : Text(
                      '${index + 1}',
                      textScaler: TextScaler.noScaling,
                      style: const TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
            ),
            line(visible: !last, done: index + 1 < completed),
          ],
        ),
        // Four labels share the row: a large text shrinks instead of breaking.
        FittedBox(
          fit: BoxFit.scaleDown,
          child: Text(
            _steps[index],
            style: theme.textTheme.labelSmall?.copyWith(
              color: done ? AppTheme.success : colors.onSurfaceVariant,
            ),
          ),
        ),
      ],
    );
  }
}

/// An alert replaces the message of the status, which it contradicts.
class _StatusMessage extends StatelessWidget {
  const _StatusMessage(this.delivery);

  final Delivery delivery;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final alert = delivery.alert;
    final (icon, message) = switch (alert) {
      DeliveryAlert.interrupted => (
        LucideIcons.triangleAlert,
        'Your driver had a problem. The delivery is on hold.',
      ),
      // The timeline tells who was absent, including during a return.
      DeliveryAlert.absence => (
        LucideIcons.triangleAlert,
        'No one was available at the last stop. We will try again.',
      ),
      DeliveryAlert.delayed => (
        LucideIcons.clock,
        'Your delivery is running late.',
      ),
      DeliveryAlert.returning => (
        LucideIcons.undo2,
        'The parcel is going back to the sender.',
      ),
      null => switch (delivery.status) {
        DeliveryStatus.requested => (
          LucideIcons.clock,
          'Request confirmed. Waiting for driver assignment.',
        ),
        DeliveryStatus.scheduled => (
          LucideIcons.check,
          'A driver has been assigned to your delivery.',
        ),
        DeliveryStatus.pickingUp => (
          LucideIcons.truck,
          'The driver is on the way to the pickup.',
        ),
        DeliveryStatus.inTransit => (
          LucideIcons.truck,
          'The parcel is on its way to the recipient.',
        ),
        DeliveryStatus.delivered => (
          LucideIcons.check,
          'The parcel was handed over to the recipient.',
        ),
        DeliveryStatus.failed => (
          LucideIcons.packageX,
          'This delivery could not be completed.',
        ),
        DeliveryStatus.cancelled => (
          LucideIcons.ban,
          'This delivery has been cancelled.',
        ),
      },
    };
    final (color, background) = alert == null
        ? deliveryStatusColors(colors, delivery.status)
        : (AppTheme.warning, AppTheme.warningContainer);
    return DecoratedBox(
      decoration: BoxDecoration(
        color: background,
        borderRadius: BorderRadius.circular(8),
      ),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
        child: Row(
          children: [
            Icon(icon, size: 20, color: color),
            const SizedBox(width: 8),
            Expanded(
              child: Text(
                message,
                style: theme.textTheme.bodyMedium?.copyWith(
                  color: color,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// Text and background of a status, shared by the badge and its message.
(Color, Color) deliveryStatusColors(
  ColorScheme colors,
  DeliveryStatus status,
) => switch (status) {
  DeliveryStatus.requested => (AppTheme.warning, AppTheme.warningContainer),
  DeliveryStatus.scheduled ||
  DeliveryStatus.pickingUp ||
  DeliveryStatus.inTransit => (
    colors.onPrimaryContainer,
    colors.primaryContainer,
  ),
  DeliveryStatus.delivered => (AppTheme.success, AppTheme.successContainer),
  DeliveryStatus.failed => (colors.onErrorContainer, colors.errorContainer),
  DeliveryStatus.cancelled => (
    colors.onSurfaceVariant,
    colors.surfaceContainerHighest,
  ),
};
