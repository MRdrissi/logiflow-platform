import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../data/driver_repository.dart';
import '../../domain/driver_route.dart';
import '../driver_labels.dart';
import '../route_controller.dart';
import 'failure_card.dart';
import 'status_chip.dart';

/// DRV-03, view A. The stops keep the order of the server, and only the next
/// one has an action.
class RouteView extends StatefulWidget {
  const RouteView({
    super.key,
    required this.controller,
    required this.onViewStop,
  });

  final RouteController controller;
  final Future<void> Function(RouteStop stop) onViewStop;

  @override
  State<RouteView> createState() => _RouteViewState();
}

class _RouteViewState extends State<RouteView> {
  static const _checkInterval = Duration(seconds: 30);

  late final Timer _checks;
  late final AppLifecycleListener _lifecycle;
  bool _opening = false;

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

  Future<void> _viewStop(RouteStop stop) async {
    setState(() => _opening = true);
    await widget.onViewStop(stop);
    if (mounted) setState(() => _opening = false);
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
                    _ReadOnlyNotice(
                      offline: failure == DriverFailure.network,
                      syncedAt: syncedAt,
                      onRetry: controller.refresh,
                    ),
                  const SizedBox(height: 12),
                ],
                if (route != null) ...[
                  _Progress(route),
                  const SizedBox(height: 12),
                  for (final (index, stop) in route.stops.indexed)
                    _StopTile(
                      number: index + 1,
                      stop: stop,
                      readOnly: failure != null,
                      onView: _opening ? null : () => _viewStop(stop),
                    ),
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
                  'My route',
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

/// The driver must know that the route can have changed since.
class _ReadOnlyNotice extends StatelessWidget {
  const _ReadOnlyNotice({
    required this.offline,
    required this.syncedAt,
    required this.onRetry,
  });

  final bool offline;
  final DateTime syncedAt;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Semantics(
      liveRegion: true,
      child: DecoratedBox(
        decoration: BoxDecoration(
          color: AppTheme.warningContainer,
          borderRadius: BorderRadius.circular(12),
        ),
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Row(
            children: [
              const Icon(LucideIcons.wifiOff, color: AppTheme.warning),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      offline ? "You're offline" : 'Could not refresh',
                      style: theme.textTheme.titleSmall?.copyWith(
                        color: AppTheme.warning,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      'Last updated ${momentLabel(syncedAt)}. Read only.',
                      style: theme.textTheme.bodyMedium,
                    ),
                  ],
                ),
              ),
              TextButton(onPressed: onRetry, child: const Text('Retry')),
            ],
          ),
        ),
      ),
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
    final km = (route.remainingDistanceKm * 10).round() / 10;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          spacing: 8,
          children: [
            Text(
              '${route.completedStops} of ${route.totalStops} stops completed',
              style: theme.textTheme.titleSmall?.copyWith(
                fontWeight: FontWeight.w700,
              ),
            ),
            if (route.nextStop != null) Text('${numberLabel(km)} km left'),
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
    required this.onView,
  });

  final int number;
  final RouteStop stop;
  final bool readOnly;
  final VoidCallback? onView;

  /// The completion time, or an estimate that is still valid.
  String? get _time {
    final completedAt = stop.completedAt;
    if (completedAt != null) return clockLabel(completedAt);
    final estimate = stop.estimatedArrivalAt;
    if (readOnly || estimate == null || estimate.isBefore(DateTime.now())) {
      return null;
    }
    return 'ETA ${clockLabel(estimate)}';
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
                  if (!completed)
                    Text(windowLabel(stop.timeWindow), style: muted),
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
                    if (!readOnly) ...[
                      const SizedBox(height: 12),
                      FilledButton(
                        onPressed: onView,
                        child: const Text('View stop'),
                      ),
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
