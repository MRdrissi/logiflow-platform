import 'package:flutter/material.dart';

import '../../../../core/theme/app_theme.dart';
import '../../data/driver_repository.dart';
import '../../domain/driver_route.dart';
import '../driver_labels.dart';
import '../route_controller.dart';
import 'incident_link.dart';
import 'status_chip.dart';
import 'sync_notice.dart';
import 'view_stop_button.dart';

/// DRV-01, view C. Reads the same route as the Route tab, so that both agree.
class ActiveRouteSection extends StatelessWidget {
  const ActiveRouteSection({
    super.key,
    required this.controller,
    required this.route,
    required this.onViewRoute,
    required this.onViewStop,
    required this.onReport,
  });

  final RouteController controller;
  final DriverRoute route;
  final VoidCallback onViewRoute;
  final Future<void> Function(RouteStop stop) onViewStop;
  final VoidCallback onReport;

  @override
  Widget build(BuildContext context) {
    final failure = controller.failure;
    final next = route.nextStop;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (failure != null) ...[
          SyncNotice(
            offline: failure == DriverFailure.network,
            syncedAt: controller.syncedAt!,
            onRetry: controller.refresh,
          ),
          const SizedBox(height: 12),
        ],
        _ProgressCard(route: route, onViewRoute: onViewRoute),
        if (next != null) ...[
          const SizedBox(height: 12),
          _NextStopCard(
            number: route.stops.indexOf(next) + 1,
            stop: next,
            readOnly: failure != null,
            blocked: controller.update != null,
            onViewStop: onViewStop,
          ),
        ],
        const SizedBox(height: 12),
        Text(
          loadLabel(route.load),
          textAlign: TextAlign.center,
          style: Theme.of(context).textTheme.titleSmall,
        ),
        IncidentLink(onPressed: onReport),
      ],
    );
  }
}

class _ProgressCard extends StatelessWidget {
  const _ProgressCard({required this.route, required this.onViewRoute});

  final DriverRoute route;
  final VoidCallback onViewRoute;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final text = theme.textTheme.bodyMedium?.copyWith(color: colors.onPrimary);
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
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: 8,
              runSpacing: 8,
              children: [
                Text(
                  'Route ${route.reference}',
                  style: theme.textTheme.titleMedium?.copyWith(
                    color: colors.onPrimary,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const StatusChip(
                  'Busy',
                  color: AppTheme.warning,
                  background: AppTheme.warningContainer,
                ),
              ],
            ),
            const SizedBox(height: 8),
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              spacing: 8,
              children: [
                Text(progressLabel(route), style: text),
                if (route.nextStop != null)
                  Text(distanceLabel(route), style: text),
              ],
            ),
            if (route.totalStops > 0) ...[
              const SizedBox(height: 8),
              ExcludeSemantics(
                child: LinearProgressIndicator(
                  value: route.completedStops / route.totalStops,
                  minHeight: 8,
                  color: colors.onPrimary,
                  backgroundColor: colors.onPrimary.withValues(alpha: 0.3),
                  borderRadius: BorderRadius.circular(4),
                ),
              ),
            ],
            const SizedBox(height: 16),
            FilledButton(
              style: FilledButton.styleFrom(
                backgroundColor: colors.onPrimary,
                foregroundColor: colors.primary,
              ),
              onPressed: onViewRoute,
              child: const Text('View route'),
            ),
          ],
        ),
      ),
    );
  }
}

class _NextStopCard extends StatelessWidget {
  const _NextStopCard({
    required this.number,
    required this.stop,
    required this.readOnly,
    required this.blocked,
    required this.onViewStop,
  });

  final int number;
  final RouteStop stop;
  final bool readOnly;

  /// The updated route must be acknowledged first.
  final bool blocked;
  final Future<void> Function(RouteStop stop) onViewStop;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final muted = theme.textTheme.bodyMedium?.copyWith(
      color: theme.colorScheme.onSurfaceVariant,
    );
    final bold = theme.textTheme.titleSmall?.copyWith(
      fontWeight: FontWeight.w700,
    );
    final eta = readOnly ? null : etaLabel(stop);
    return Card.outlined(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              spacing: 8,
              children: [
                Semantics(header: true, child: Text('Next stop', style: bold)),
                if (eta != null) Text(eta, style: bold),
              ],
            ),
            const SizedBox(height: 8),
            Text(
              '${stopLabel(stop.type)} · Stop $number · '
              '#${stop.deliveryReference}',
              style: muted,
            ),
            const SizedBox(height: 4),
            Text(addressLabel(stop.address), style: bold),
            if (stop.type != StopType.parcelReturn)
              Text(windowLabel(stop.timeWindow), style: muted),
            if (!readOnly && !blocked) ...[
              const SizedBox(height: 12),
              ViewStopButton(stop: stop, onViewStop: onViewStop),
            ],
          ],
        ),
      ),
    );
  }
}
