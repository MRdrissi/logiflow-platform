import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../data/driver_repository.dart';
import '../../domain/mission.dart';
import '../driver_labels.dart';
import '../mission_controller.dart';
import 'failure_card.dart';
import 'status_chip.dart';

/// DRV-02, views A (new assignment), B (acknowledged) and C (removed).
/// A removed mission only leads to the updated route.
class MissionView extends StatefulWidget {
  const MissionView({
    super.key,
    required this.repository,
    required this.mission,
    required this.depotName,
    required this.onViewRoute,
    required this.onChanged,
  });

  final DriverRepository repository;
  final Mission mission;
  final String? depotName;
  final VoidCallback onViewRoute;

  /// Receives the latest mission, to reopen this view without older data.
  final ValueChanged<Mission> onChanged;

  @override
  State<MissionView> createState() => _MissionViewState();
}

class _MissionViewState extends State<MissionView> {
  /// Until the push notifications of EPIC-06.
  static const _checkInterval = Duration(seconds: 30);

  late final MissionController _controller;
  late final Timer _checks;
  late final AppLifecycleListener _lifecycle;

  @override
  void initState() {
    super.initState();
    _controller = MissionController(widget.repository, widget.mission);
    _controller.addListener(() {
      final mission = _controller.mission;
      if (mission != null) widget.onChanged(mission);
    });
    unawaited(_controller.refresh());
    _checks = Timer.periodic(_checkInterval, (_) {
      final state = WidgetsBinding.instance.lifecycleState;
      if (state == null || state == AppLifecycleState.resumed) {
        unawaited(_controller.check());
      }
    });
    _lifecycle = AppLifecycleListener(onResume: () => _controller.check());
  }

  @override
  void dispose() {
    _checks.cancel();
    _lifecycle.dispose();
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return ListenableBuilder(
      listenable: _controller,
      builder: (context, _) {
        final mission = _controller.mission;
        final failure = _controller.failure;
        final title = switch (mission?.status) {
          MissionStatus.assigned => 'New assignment',
          MissionStatus.acknowledged ||
          MissionStatus.incoming ||
          MissionStatus.completed ||
          MissionStatus.failed => 'Assignment details',
          MissionStatus.cancelled ||
          MissionStatus.reassigned => 'Assignment removed',
          null => 'Assignment',
        };
        return RefreshIndicator(
          onRefresh: _controller.refresh,
          child: SingleChildScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Semantics(
                  header: true,
                  child: Text(
                    title,
                    style: theme.textTheme.headlineSmall?.copyWith(
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ),
                Text(
                  [dayLabel(DateTime.now()), ?widget.depotName].join(' · '),
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
                const SizedBox(height: 12),
                if (failure != null) ...[
                  FailureCard(
                    message: driverFailureMessage(failure),
                    onRetry: _controller.loading || _controller.acknowledging
                        ? null
                        : _controller.refresh,
                  ),
                  const SizedBox(height: 12),
                ],
                if (mission != null) ..._content(mission),
              ],
            ),
          ),
        );
      },
    );
  }

  List<Widget> _content(Mission mission) {
    final acknowledging = _controller.acknowledging;
    if (mission.isRemoved) {
      return [
        _Notice(mission),
        const SizedBox(height: 12),
        _RemovedCard(mission),
        const SizedBox(height: 16),
        Text(
          'Both stops were removed from ${mission.routeReference}.\n'
          'Check the updated route before leaving.',
          textAlign: TextAlign.center,
        ),
        const SizedBox(height: 20),
        FilledButton(
          onPressed: widget.onViewRoute,
          child: const Text('View updated route'),
        ),
      ];
    }
    return [
      _Notice(mission),
      const SizedBox(height: 12),
      _MissionCard(mission),

      const SizedBox(height: 20),
      if (mission.canAcknowledge)
        FilledButton(
          onPressed: acknowledging ? null : _controller.acknowledge,
          child: Text(acknowledging ? 'Acknowledging...' : 'Acknowledge'),
        )
      else
        FilledButton(
          onPressed: widget.onViewRoute,
          child: const Text('View route'),
        ),
      const SizedBox(height: 8),
      // DRV-06 belongs to EPIC-04, which will activate this link.
      if (!mission.isClosed)
        TextButton.icon(
          onPressed: null,
          icon: const Icon(LucideIcons.triangleAlert, size: 20),
          label: const Text('Report an incident (coming soon)'),
        ),
    ];
  }
}

class _Notice extends StatelessWidget {
  const _Notice(this.mission);

  final Mission mission;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final (icon, title, detail, color, background) = switch (mission.status) {
      MissionStatus.assigned => (
        LucideIcons.bell,
        'Assigned ${momentLabel(mission.assignedAt)}',
        'Your route includes this delivery.',
        colors.onPrimaryContainer,
        colors.primaryContainer,
      ),
      MissionStatus.acknowledged => (
        LucideIcons.check,
        'Acknowledged ${momentLabel(mission.acknowledgedAt!)}',
        mission.pickupStartedAt == null
            ? 'Pickup has not started.'
            : 'This delivery is in progress.',
        AppTheme.success,
        AppTheme.successContainer,
      ),
      MissionStatus.incoming => (
        LucideIcons.packagePlus,
        'Transfer from another driver',
        'Meet the driver at the pickup point to receive the parcel.',
        AppTheme.warning,
        AppTheme.warningContainer,
      ),
      MissionStatus.completed => (
        LucideIcons.packageCheck,
        'Delivered ${momentLabel(mission.completedAt!)}',
        'The parcel was handed over to the recipient.',
        AppTheme.success,
        AppTheme.successContainer,
      ),
      MissionStatus.failed => (
        LucideIcons.packageX,
        'Closed ${momentLabel(mission.completedAt!)}',
        'The delivery failed. You have no parcel to keep.',
        AppTheme.warning,
        AppTheme.warningContainer,
      ),
      // The server never names the new driver.
      MissionStatus.cancelled || MissionStatus.reassigned => (
        LucideIcons.triangleAlert,
        mission.status == MissionStatus.cancelled
            ? 'Cancelled by the client'
            : 'Reassigned to another driver',
        mission.status == MissionStatus.cancelled
            ? 'The pickup had not started.'
            : 'You no longer have this delivery.',
        AppTheme.warning,
        AppTheme.warningContainer,
      ),
    };
    return Semantics(
      liveRegion: true,
      child: DecoratedBox(
        decoration: BoxDecoration(
          color: background,
          borderRadius: BorderRadius.circular(12),
        ),
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Row(
            children: [
              Icon(icon, color: color),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      title,
                      style: theme.textTheme.titleSmall?.copyWith(
                        color: color,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(detail, style: theme.textTheme.bodyMedium),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _MissionCard extends StatelessWidget {
  const _MissionCard(this.mission);

  final Mission mission;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final parcel = mission.parcel;
    return Card.outlined(
      margin: EdgeInsets.zero,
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
                  '#${mission.reference}',
                  style: theme.textTheme.titleMedium?.copyWith(
                    fontWeight: FontWeight.w700,
                  ),
                ),
                // Status of the delivery: an acknowledgement keeps it Scheduled.
                StatusChip(
                  switch (mission.status) {
                    MissionStatus.completed => 'Delivered',
                    MissionStatus.failed => 'Failed',
                    _ when mission.pickupStartedAt != null => 'In progress',
                    _ => 'Scheduled',
                  },
                  color: colors.onPrimaryContainer,
                  background: colors.primaryContainer,
                ),
              ],
            ),
            const SizedBox(height: 4),
            Text(
              '${dayLabel(mission.routeDate)} · ${mission.routeReference}',
              style: theme.textTheme.bodyMedium?.copyWith(
                color: colors.onSurfaceVariant,
              ),
            ),
            const SizedBox(height: 16),
            _Point('Pickup', LucideIcons.locateFixed, mission.pickup),
            const SizedBox(height: 16),
            _Point('Drop-off', LucideIcons.mapPin, mission.destination),
            const Divider(height: 32),
            Text(
              [
                categoryLabel(parcel.category),
                '${numberLabel(parcel.weightKg)} kg',
                if (parcel.fragile) 'Fragile',
              ].join(' · '),
              style: theme.textTheme.bodyMedium?.copyWith(
                fontWeight: FontWeight.w700,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _RemovedCard extends StatelessWidget {
  const _RemovedCard(this.mission);

  final Mission mission;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return Card.outlined(
      margin: EdgeInsets.zero,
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
                  '#${mission.reference}',
                  style: theme.textTheme.titleMedium?.copyWith(
                    fontWeight: FontWeight.w700,
                  ),
                ),
                StatusChip(
                  mission.status == MissionStatus.cancelled
                      ? 'Cancelled'
                      : 'Reassigned',
                  color: colors.onErrorContainer,
                  background: colors.errorContainer,
                ),
              ],
            ),
            for (final (label, value) in [
              ('Pickup', addressLabel(mission.pickup.address)),
              ('Drop-off', addressLabel(mission.destination.address)),
              ('Removed', momentLabel(mission.removedAt!)),
            ])
              Padding(
                padding: const EdgeInsets.only(top: 12),
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      label,
                      style: theme.textTheme.bodyMedium?.copyWith(
                        color: colors.onSurfaceVariant,
                      ),
                    ),
                    const SizedBox(width: 16),
                    Expanded(
                      child: Text(
                        value,
                        textAlign: TextAlign.end,
                        style: theme.textTheme.bodyMedium?.copyWith(
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                  ],
                ),
              ),
          ],
        ),
      ),
    );
  }
}

class _Point extends StatelessWidget {
  const _Point(this.label, this.icon, this.point);

  final String label;
  final IconData icon;
  final MissionPoint point;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Icon(icon, size: 20, color: theme.colorScheme.primary),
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
                    label,
                    style: theme.textTheme.titleSmall?.copyWith(
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  Text(
                    windowLabel(point.timeWindow),
                    style: theme.textTheme.bodyMedium?.copyWith(
                      color: theme.colorScheme.onSurfaceVariant,
                    ),
                  ),
                ],
              ),
              Text(
                addressLabel(point.address),
                style: theme.textTheme.bodyMedium,
              ),
            ],
          ),
        ),
      ],
    );
  }
}
