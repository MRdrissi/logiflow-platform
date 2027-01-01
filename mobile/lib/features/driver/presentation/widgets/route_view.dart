import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../data/driver_repository.dart';
import '../../domain/driver_route.dart';
import '../../domain/mission.dart';
import '../driver_labels.dart';
import '../route_controller.dart';
import 'detail_row.dart';
import 'failure_card.dart';
import 'incident_link.dart';
import 'route_update_notice.dart';
import 'status_chip.dart';
import 'stop_view.dart';
import 'sync_notice.dart';
import 'view_stop_button.dart';

/// DRV-03, views A and C (updated route). The stops keep the order of the
/// server. Only the next one has an action, once the update is acknowledged.
class RouteView extends StatefulWidget {
  const RouteView({
    super.key,
    required this.controller,
    required this.onViewStop,
    required this.onReport,
  });

  final RouteController controller;
  final Future<void> Function(RouteStop stop) onViewStop;
  final VoidCallback onReport;

  @override
  State<RouteView> createState() => _RouteViewState();
}

class _RouteViewState extends State<RouteView> {
  static const _checkInterval = Duration(seconds: 30);

  late final Timer _checks;
  late final AppLifecycleListener _lifecycle;

  @override
  void initState() {
    super.initState();
    _checks = Timer.periodic(_checkInterval, (_) {
      final state = WidgetsBinding.instance.lifecycleState;
      if (state == null || state == AppLifecycleState.resumed) {
        unawaited(widget.controller.check());
      }
    });
    _lifecycle = AppLifecycleListener(
      onResume: () => widget.controller.check(),
    );
  }

  @override
  void dispose() {
    _checks.cancel();
    _lifecycle.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final controller = widget.controller;
    return ListenableBuilder(
      listenable: controller,
      builder: (context, _) {
        final route = controller.route;
        final failure = controller.failure;
        final syncedAt = controller.syncedAt;
        final update = controller.update;
        return RefreshIndicator(
          onRefresh: controller.refresh,
          child: SingleChildScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                _Header(controller: controller),
                const SizedBox(height: 12),
                if (failure != null) ...[
                  if (syncedAt == null)
                    FailureCard(
                      message: driverFailureMessage(failure),
                      onRetry: controller.refresh,
                    )
                  else
                    SyncNotice(
                      offline: failure == DriverFailure.network,
                      syncedAt: syncedAt,
                      onRetry: controller.refresh,
                    ),
                  const SizedBox(height: 12),
                ],
                if (route != null) ...[
                  if (update != null) ..._changes(update) else _Progress(route),
                  const SizedBox(height: 12),
                  for (final (index, stop) in route.stops.indexed)
                    _StopTile(
                      number: index + 1,
                      stop: stop,
                      readOnly: failure != null,
                      update: update,
                      onViewStop: widget.onViewStop,
                    ),
                  if (update != null) ..._acknowledgement(),
                ] else if (syncedAt != null)
                  const _NoRoute()
                else if (failure == null)
                  const LinearProgressIndicator(
                    semanticsLabel: 'Loading your route',
                  ),
              ],
            ),
          ),
        );
      },
    );
  }

  /// View C, before the stops.
  List<Widget> _changes(RouteUpdate update) => [
    RouteUpdateNotice(update),
    for (final mission in update.missions) ...[
      const SizedBox(height: 12),
      _Handoff(mission, update),
    ],
  ];

  List<Widget> _acknowledgement() {
    final controller = widget.controller;
    final refusal = controller.refusal;
    final acknowledging = controller.acknowledging;
    return [
      const SizedBox(height: 4),
      if (refusal != null) ...[
        FailureCard(
          message: driverFailureMessage(refusal),
          canRetry: false,
          onRetry: null,
        ),
        const SizedBox(height: 12),
      ],
      const StopHint('Confirm receipt before resuming delivery.'),
      FilledButton(
        onPressed: acknowledging || controller.failure != null
            ? null
            : controller.acknowledgeUpdate,
        child: Text(acknowledging ? 'Acknowledging...' : 'Acknowledge update'),
      ),
      const SizedBox(height: 8),
      IncidentLink(onPressed: widget.onReport),
    ];
  }
}

/// A parcel to receive from another driver.
class _Handoff extends StatelessWidget {
  const _Handoff(this.mission, this.update);

  final Mission mission;
  final RouteUpdate update;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final transfer = update.transfers[mission.deliveryId];
    return StopPanel(
      title: '#${mission.reference}',
      children: [
        const SizedBox(height: 8),
        Align(
          alignment: Alignment.centerLeft,
          child: StatusChip(
            'In transit',
            color: colors.onPrimaryContainer,
            background: colors.primaryContainer,
          ),
        ),
        if (transfer != null)
          DetailRow(
            'From',
            '${transfer.from.name} · ${transfer.incidentReference}',
          ),
      ],
    );
  }
}

class _Header extends StatelessWidget {
  const _Header({required this.controller});

  final RouteController controller;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final route = controller.route;
    return Row(
      children: [
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Semantics(
                header: true,
                child: Text(
                  controller.update == null ? 'My route' : 'Updated route',
                  style: theme.textTheme.headlineSmall?.copyWith(
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
              if (route != null)
                Text(
                  '${route.reference} · ${dayLabel(route.date)}',
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
            ],
          ),
        ),
        IconButton(
          tooltip: 'Refresh',
          onPressed: controller.loading ? null : controller.refresh,
          icon: const Icon(LucideIcons.refreshCw, size: 20),
        ),
      ],
    );
  }
}

class _Progress extends StatelessWidget {
  const _Progress(this.route);

  final DriverRoute route;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    if (route.stops.isEmpty) {
      return const Text('No stops left on this route.');
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          spacing: 8,
          children: [
            Text(
              progressLabel(route),
              style: theme.textTheme.titleSmall?.copyWith(
                fontWeight: FontWeight.w700,
              ),
            ),
            if (route.nextStop != null) Text(distanceLabel(route)),
          ],
        ),
        const SizedBox(height: 8),
        ExcludeSemantics(
          child: LinearProgressIndicator(
            value: route.completedStops / route.totalStops,
            minHeight: 8,
            borderRadius: BorderRadius.circular(4),
          ),
        ),
      ],
    );
  }
}

class _NoRoute extends StatelessWidget {
  const _NoRoute();

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 36),
      child: Column(
        children: [
          Icon(
            LucideIcons.route,
            size: 64,
            color: Theme.of(context).colorScheme.primary,
          ),
          const SizedBox(height: 16),
          const Text(
            'No route is planned.\nYour stops appear here after an assignment.',
            textAlign: TextAlign.center,
          ),
        ],
      ),
    );
  }
}

class _StopTile extends StatelessWidget {
  const _StopTile({
    required this.number,
    required this.stop,
    required this.readOnly,
    required this.update,
    required this.onViewStop,
  });

  final int number;
  final RouteStop stop;
  final bool readOnly;
  final RouteUpdate? update;
  final Future<void> Function(RouteStop stop) onViewStop;

  /// Null unless the stop belongs to a parcel to receive.
  String? get _handoff {
    final changes = update;
    if (changes == null ||
        !changes.missions.any((m) => m.deliveryId == stop.deliveryId)) {
      return null;
    }
    final from = changes.transfers[stop.deliveryId]?.from.firstName;
    return switch (stop.type) {
      StopType.pickup =>
        'Meet ${from ?? 'the other driver'} to receive the parcel',
      StopType.dropOff => 'Drop-off after handoff',
      StopType.parcelReturn => 'Return after handoff',
    };
  }

  /// The completion time, or an estimate that is still valid.
  String? get _time {
    final completedAt = stop.completedAt;
    if (completedAt != null) return clockLabel(completedAt);
    return readOnly ? null : etaLabel(stop);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final isNext = stop.status == StopStatus.next;
    final completed = stop.status == StopStatus.completed;
    final muted = theme.textTheme.bodyMedium?.copyWith(
      color: colors.onSurfaceVariant,
    );
    final time = _time;
    final handoff = _handoff;
    return Card.outlined(
      margin: const EdgeInsets.only(bottom: 8),
      shape: isNext
          ? RoundedRectangleBorder(
              side: BorderSide(color: colors.primary, width: 2),
              borderRadius: BorderRadius.circular(12),
            )
          : null,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            CircleAvatar(
              radius: 14,
              backgroundColor: completed
                  ? AppTheme.successContainer
                  : isNext
                  ? colors.primary
                  : colors.surfaceContainerHighest,
              foregroundColor: completed
                  ? AppTheme.success
                  : isNext
                  ? colors.onPrimary
                  : colors.onSurfaceVariant,
              child: completed
                  ? const Icon(
                      LucideIcons.check,
                      size: 16,
                      semanticLabel: 'Completed',
                    )
                  : Text(
                      '$number',
                      textScaler: TextScaler.noScaling,
                      style: const TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Wrap(
                    alignment: WrapAlignment.spaceBetween,
                    spacing: 8,
                    children: [
                      Text(
                        addressLabel(stop.address),
                        style: theme.textTheme.titleSmall?.copyWith(
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      if (time != null) Text(time, style: muted),
                    ],
                  ),
                  const SizedBox(height: 4),
                  Text(
                    '${stopLabel(stop.type)} · #${stop.deliveryReference}',
                    style: muted,
                  ),
                  // Nothing was agreed with the sender for a return.
                  if (!completed && stop.type != StopType.parcelReturn)
                    Text(windowLabel(stop.timeWindow), style: muted),
                  if (handoff != null) ...[
                    const SizedBox(height: 4),
                    Text(handoff),
                    if (stop.type != StopType.pickup) ...[
                      const SizedBox(height: 8),
                      const Align(
                        alignment: Alignment.centerLeft,
                        child: StatusChip(
                          'On hold',
                          color: AppTheme.warning,
                          background: AppTheme.warningContainer,
                        ),
                      ),
                    ],
                  ],
                  if (isNext) ...[
                    const SizedBox(height: 8),
                    Align(
                      alignment: Alignment.centerLeft,
                      child: StatusChip(
                        'Next stop',
                        color: colors.onPrimaryContainer,
                        background: colors.primaryContainer,
                      ),
                    ),
                    if (!readOnly && update == null) ...[
                      const SizedBox(height: 12),
                      ViewStopButton(stop: stop, onViewStop: onViewStop),
                    ],
                  ],
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
