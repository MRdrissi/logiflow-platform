import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../domain/delivery.dart';

/// CLI-05. The detail controller supplies completed events, newest first.
/// Expanding the card never starts another read.
class DeliveryTimeline extends StatefulWidget {
  const DeliveryTimeline({
    super.key,
    required this.events,
    required this.onRetry,
    this.loading = false,
    this.hasError = false,
  });

  final List<DeliveryEvent> events;
  final Future<void> Function() onRetry;
  final bool loading;
  final bool hasError;

  @override
  State<DeliveryTimeline> createState() => _DeliveryTimelineState();
}

class _DeliveryTimelineState extends State<DeliveryTimeline> {
  bool _expanded = false;
  bool _retrying = false;

  Future<void> _retry() async {
    if (_retrying || widget.loading || !widget.hasError) return;
    setState(() => _retrying = true);
    try {
      await widget.onRetry();
    } finally {
      if (mounted) setState(() => _retrying = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final loading = widget.loading || _retrying;
    return Card.outlined(
      margin: EdgeInsets.zero,
      clipBehavior: Clip.antiAlias,
      color: colors.surface,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(
            button: true,
            expanded: _expanded,
            hint: _expanded ? 'Collapse timeline' : 'Expand timeline',
            child: InkWell(
              onTap: () => setState(() => _expanded = !_expanded),
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 13,
                ),
                child: Row(
                  children: [
                    Icon(Icons.history, size: 22, color: colors.primary),
                    const SizedBox(width: 10),
                    Expanded(
                      child: Text(
                        'Delivery timeline',
                        style: theme.textTheme.titleSmall?.copyWith(
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                    if (!_expanded && widget.hasError && !loading)
                      Icon(
                        Icons.error_outline,
                        color: colors.error,
                        size: 20,
                        semanticLabel: 'Timeline unavailable',
                      ),
                    const SizedBox(width: 6),
                    Icon(
                      _expanded
                          ? LucideIcons.chevronDown
                          : LucideIcons.chevronRight,
                      color: colors.primary,
                      size: 18,
                    ),
                  ],
                ),
              ),
            ),
          ),
          if (_expanded) ...[
            const Divider(height: 1, indent: 14, endIndent: 14),
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 14),
              child: _body(loading),
            ),
          ],
        ],
      ),
    );
  }

  Widget _body(bool loading) {
    if (loading) {
      return const LinearProgressIndicator(
        semanticsLabel: 'Loading delivery timeline',
      );
    }
    if (widget.hasError) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Text('Could not load the delivery timeline.'),
          TextButton(onPressed: _retry, child: const Text('Retry')),
        ],
      );
    }

    // Only the public business events supported by the v2 client belong here.
    final visible = widget.events
        .where(
          (event) =>
              event.type == 'DeliveryCreated' ||
              event.type == 'DeliveryAssigned' ||
              event.type == 'DeliveryReassigned' ||
              event.type == 'DeliveryPickupStarted' ||
              event.type == 'DeliveryPickupReached' ||
              event.type == 'DeliveryCollected' ||
              event.type == 'DeliveryDropOffStarted' ||
              event.type == 'DeliveryDropOffReached' ||
              event.type == 'DeliveryRecipientVerified' ||
              event.type == 'DeliveryAttemptFailed' ||
              event.type == 'DeliveryInterrupted' ||
              event.type == 'DeliveryResumed' ||
              event.type == 'DeliveryReturnRequired' ||
              event.type == 'DeliveryReturnStarted' ||
              event.type == 'DeliveryReturnReached' ||
              event.type == 'DeliveryReturned' ||
              event.type == 'DeliveryFailed' ||
              event.type == 'DeliveryCompleted' ||
              event.type == 'DeliveryCancelled',
        )
        .toList(growable: false);
    if (visible.isEmpty) {
      return const Text('No delivery events available.');
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (var i = 0; i < visible.length; i++)
          _EventRow(
            event: visible[i],
            first: i == 0,
            last: i == visible.length - 1,
          ),
      ],
    );
  }
}

class _EventRow extends StatelessWidget {
  const _EventRow({
    required this.event,
    required this.first,
    required this.last,
  });

  final DeliveryEvent event;
  final bool first;
  final bool last;

  String _timestamp(BuildContext context) {
    final local = event.occurredAt?.toLocal();
    if (local == null) return 'Date and time unavailable';
    final l10n = MaterialLocalizations.of(context);
    final date = l10n.formatShortDate(local);
    final time = l10n.formatTimeOfDay(
      TimeOfDay.fromDateTime(local),
      alwaysUse24HourFormat: true,
    );
    return '$date · $time';
  }

  /// The forecast of a resumed delivery. The agreed window stays the same.
  String _resumption(BuildContext context) {
    final arrival = event.estimatedArrivalAt?.toLocal();
    if (arrival == null) return 'The delivery is on its way again.';
    final l10n = MaterialLocalizations.of(context);
    final time = l10n.formatTimeOfDay(
      TimeOfDay.fromDateTime(arrival),
      alwaysUse24HourFormat: true,
    );
    final day = DateUtils.isSameDay(arrival, event.occurredAt?.toLocal())
        ? ''
        : '${l10n.formatShortDate(arrival)} · ';
    final delay = event.delayMinutes ?? 0;
    return 'Expected at $day$time${delay > 0 ? ', $delay min late' : ''}.';
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final (label, description) = switch (event.type) {
      'DeliveryAssigned' => ('Scheduled', 'Driver assigned.'),
      'DeliveryReassigned' => ('Reassigned', 'Delivery assignment updated.'),
      'DeliveryPickupStarted' => ('Picking up', 'Driver on the way to pickup.'),
      'DeliveryPickupReached' => ('At pickup', 'Driver arrived at pickup.'),
      'DeliveryCollected' => ('In transit', 'Parcel collected.'),
      'DeliveryDropOffStarted' => (
        'On the way',
        'Driver on the way to the recipient.',
      ),
      'DeliveryDropOffReached' => (
        'At drop-off',
        'Driver arrived at drop-off.',
      ),
      'DeliveryRecipientVerified' => (
        'Code verified',
        'Recipient code verified.',
      ),
      // A return is tried until it succeeds.
      'DeliveryAttemptFailed' when event.operation == 'RETURN' => (
        'Return not completed',
        'Attempt ${event.attempt ?? 1}.',
      ),
      'DeliveryAttemptFailed' => (
        event.status == DeliveryStatus.pickingUp
            ? 'Sender unavailable'
            : 'Recipient unavailable',
        'Attempt ${event.attempt ?? 1} of 2.',
      ),
      'DeliveryReturnRequired' => (
        'Return planned',
        'The parcel could not be handed over. It goes back to the sender.',
      ),
      'DeliveryReturnStarted' => (
        'Returning',
        'Driver on the way to the sender.',
      ),
      'DeliveryReturnReached' => (
        'At return point',
        'Driver arrived at the sender.',
      ),
      'DeliveryReturned' => ('Returned', 'Parcel given back to the sender.'),
      'DeliveryFailed' => ('Failed', 'Delivery closed without a handover.'),
      'DeliveryInterrupted' => (
        'Interrupted',
        'Your driver had a problem. The delivery is on hold.',
      ),
      'DeliveryResumed' => ('Resumed', _resumption(context)),
      'DeliveryCompleted' => ('Delivered', 'Parcel handed over.'),
      'DeliveryCancelled' => ('Cancelled', 'Delivery request cancelled.'),
      _ => ('Confirmed', 'Delivery request created.'),
    };
    final secondary = theme.textTheme.bodySmall?.copyWith(
      color: colors.onSurfaceVariant,
    );
    final completedColor = theme.brightness == Brightness.light
        ? const Color(0xFF168044)
        : const Color(0xFF78DB9F);

    return MergeSemantics(
      child: Stack(
        children: [
          if (!first || !last)
            PositionedDirectional(
              start: 5,
              top: first ? 10 : 0,
              bottom: last ? null : 0,
              height: last ? 10 : null,
              width: 2,
              child: ColoredBox(color: colors.outlineVariant),
            ),
          PositionedDirectional(
            start: 1,
            top: 5,
            child: DecoratedBox(
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                color: first ? colors.primary : completedColor,
              ),
              child: const SizedBox.square(dimension: 10),
            ),
          ),
          Padding(
            padding: EdgeInsetsDirectional.only(
              start: 24,
              bottom: last ? 0 : 16,
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  label,
                  style: theme.textTheme.titleSmall?.copyWith(
                    fontWeight: FontWeight.w700,
                  ),
                ),
                Text(_timestamp(context), style: secondary),
                Text(description, style: secondary),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
