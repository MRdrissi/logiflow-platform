import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../domain/driver.dart';
import '../../domain/mission.dart';
import '../driver_home_controller.dart';
import '../driver_labels.dart';

/// DRV-01, views A (offline) and B (available). View C belongs to EPIC-04:
/// until then, a busy driver only sees the status, without any action.
/// This widget owns its scroll view, so it needs a bounded height.
class DriverDashboard extends StatelessWidget {
  const DriverDashboard({super.key, required this.controller});

  final DriverHomeController controller;

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: controller,
      builder: (context, _) {
        final driver = controller.driver;
        final failure = controller.driverFailure;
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
                  _Failure(
                    message: driver == null
                        ? driverFailureMessage(failure)
                        : 'Could not refresh your profile. '
                              'Showing the last known status.',
                    onRetry: controller.loading ? null : controller.refresh,
                  ),
                  const SizedBox(height: 12),
                ],
                if (driver != null) ...[
                  _ShiftCard(controller: controller, driver: driver),
                  const _SectionTitle('Your vehicle'),
                  _VehicleCard(vehicle: driver.vehicle),
                  const _SectionTitle('Assignments'),
                  _Assignments(controller: controller, driver: driver),
                ] else if (failure == null)
                  const Padding(
                    padding: EdgeInsets.symmetric(vertical: 10),
                    child: LinearProgressIndicator(
                      semanticsLabel: 'Loading your profile',
                    ),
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

  final DriverHomeController controller;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final driver = controller.driver;
    final today = dayLabel(DateTime.now());
    return Row(
      children: [
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Semantics(
                header: true,
                child: Text(
                  driver == null ? 'Hello!' : 'Hello, ${driver.firstName}!',
                  style: theme.textTheme.headlineSmall?.copyWith(
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
              Text(
                driver == null ? today : '${driver.depot.name} · $today',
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

class _ShiftCard extends StatelessWidget {
  const _ShiftCard({required this.controller, required this.driver});

  final DriverHomeController controller;
  final Driver driver;

  String get _message {
    if (driver.availability == DriverAvailability.busy) {
      return 'You are on a route. You can end your shift once it is completed.';
    }
    final startedAt = driver.shiftStartedAt?.toLocal();
    if (startedAt == null) {
      return 'Start your shift to receive new assignments.';
    }
    // Closing the application never ends a shift: it can be from another day.
    final day = DateUtils.isSameDay(startedAt, DateTime.now())
        ? ''
        : 'on ${dayLabel(startedAt)} ';
    return 'Your shift started ${day}at ${clockLabel(startedAt)}.\n'
        'You can receive new assignments.';
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final failure = controller.shiftFailure;
    final changing = controller.changingShift;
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
                  'Shift status',
                  style: theme.textTheme.titleMedium?.copyWith(
                    color: colors.onPrimary,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                _AvailabilityChip(driver.availability),
              ],
            ),
            const SizedBox(height: 8),
            Text(
              _message,
              style: theme.textTheme.bodyMedium?.copyWith(
                color: colors.onPrimary,
              ),
            ),
            if (failure != null) ...[
              const SizedBox(height: 12),
              Semantics(
                liveRegion: true,
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    color: colors.errorContainer,
                    borderRadius: BorderRadius.circular(12),
                  ),
                  child: Padding(
                    padding: const EdgeInsets.all(12),
                    child: Text(
                      driverFailureMessage(failure),
                      style: TextStyle(color: colors.onErrorContainer),
                    ),
                  ),
                ),
              ),
            ],
            if (driver.availability != DriverAvailability.busy) ...[
              const SizedBox(height: 16),
              FilledButton(
                style: FilledButton.styleFrom(
                  backgroundColor: colors.onPrimary,
                  foregroundColor: colors.primary,
                  disabledBackgroundColor: colors.onPrimary.withValues(
                    alpha: 0.7,
                  ),
                  disabledForegroundColor: colors.primary,
                ),
                onPressed: changing
                    ? null
                    : driver.onShift
                    ? controller.endShift
                    : controller.startShift,
                child: Text(switch ((driver.onShift, changing)) {
                  (false, false) => 'Start shift',
                  (false, true) => 'Starting shift...',
                  (true, false) => 'End shift',
                  (true, true) => 'Ending shift...',
                }),
              ),
            ],
          ],
        ),
      ),
    );
  }
}

class _AvailabilityChip extends StatelessWidget {
  const _AvailabilityChip(this.availability);

  final DriverAvailability availability;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return switch (availability) {
      DriverAvailability.offline => _Chip(
        'Offline',
        color: colors.onSurfaceVariant,
        background: colors.surface,
      ),
      DriverAvailability.available => const _Chip(
        'Available',
        color: AppTheme.success,
        background: AppTheme.successContainer,
      ),
      DriverAvailability.busy => const _Chip(
        'Busy',
        color: AppTheme.warning,
        background: AppTheme.warningContainer,
      ),
    };
  }
}

class _Chip extends StatelessWidget {
  const _Chip(this.label, {required this.color, required this.background});

  final String label;
  final Color color;
  final Color background;

  @override
  Widget build(BuildContext context) {
    return DecoratedBox(
      decoration: ShapeDecoration(
        color: background,
        shape: const StadiumBorder(),
      ),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(Icons.circle, size: 8, color: color),
            const SizedBox(width: 8),
            Flexible(
              child: Text(
                label,
                style: Theme.of(context).textTheme.labelMedium
                    ?.copyWith(color: color, fontWeight: FontWeight.w600),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _SectionTitle extends StatelessWidget {
  const _SectionTitle(this.title);

  final String title;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 20, bottom: 8),
      child: Semantics(
        header: true,
        child: Text(
          title,
          style: Theme.of(context).textTheme.titleMedium
              ?.copyWith(fontWeight: FontWeight.w700),
        ),
      ),
    );
  }
}

class _VehicleCard extends StatelessWidget {
  const _VehicleCard({required this.vehicle});

  final DriverVehicle vehicle;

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
            Row(
              children: [
                DecoratedBox(
                  decoration: BoxDecoration(
                    color: colors.primaryContainer,
                    borderRadius: BorderRadius.circular(12),
                  ),
                  child: Padding(
                    padding: const EdgeInsets.all(12),
                    child: Icon(
                      LucideIcons.truck,
                      color: colors.onPrimaryContainer,
                    ),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: _TwoLines(
                    '${vehicle.brand} ${vehicle.model}',
                    vehicle.registrationNumber,
                  ),
                ),
              ],
            ),
            const Divider(height: 24),
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              spacing: 8,
              children: [
                Text(
                  'Capacity',
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: colors.onSurfaceVariant,
                  ),
                ),
                Text(
                  '${numberLabel(vehicle.maxWeightKg)} kg · '
                  '${numberLabel(vehicle.maxVolumeM3)} m³',
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: colors.primary,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

/// A driver who is offline still sees the missions already received.
class _Assignments extends StatelessWidget {
  const _Assignments({required this.controller, required this.driver});

  final DriverHomeController controller;
  final Driver driver;

  @override
  Widget build(BuildContext context) {
    final missions = controller.missions;
    final failure = controller.missionsFailure;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (failure != null) ...[
          _Failure(
            message: missions == null
                ? 'Could not load your assignments.'
                : 'Could not refresh your assignments. Showing saved results.',
            onRetry: controller.loading ? null : controller.refresh,
          ),
          const SizedBox(height: 8),
        ],
        if (missions == null && failure == null)
          const LinearProgressIndicator(
            semanticsLabel: 'Loading your assignments',
          ),
        if (missions != null && missions.isEmpty)
          switch (driver.availability) {
            DriverAvailability.offline => const _AssignmentCard(
              title: "You're off duty",
              detail: 'New assignments are paused.',
            ),
            _ => const _AssignmentCard(
              title: 'No assignments yet',
              detail: "You'll be notified here.",
            ),
          },
        for (final mission in missions ?? const <Mission>[])
          Padding(
            key: ValueKey(mission.deliveryId),
            padding: const EdgeInsets.only(bottom: 8),
            child: _MissionCard(mission),
          ),
      ],
    );
  }
}

class _MissionCard extends StatelessWidget {
  const _MissionCard(this.mission);

  final Mission mission;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return _AssignmentCard(
      title: '#${mission.reference}',
      detail:
          '${mission.pickup.address.city} → '
          '${mission.destination.address.city}\n'
          '${dayLabel(mission.routeDate)} · '
          '${clockLabel(mission.pickup.timeWindow.startAt)} – '
          '${clockLabel(mission.pickup.timeWindow.endAt)}',
      chip: switch (mission.status) {
        MissionStatus.assigned => const _Chip(
          'New',
          color: AppTheme.warning,
          background: AppTheme.warningContainer,
        ),
        MissionStatus.acknowledged => const _Chip(
          'Acknowledged',
          color: AppTheme.success,
          background: AppTheme.successContainer,
        ),
        MissionStatus.cancelled || MissionStatus.reassigned => _Chip(
          mission.status == MissionStatus.cancelled
              ? 'Cancelled'
              : 'Reassigned',
          color: colors.onErrorContainer,
          background: colors.errorContainer,
        ),
      },
    );
  }
}

class _AssignmentCard extends StatelessWidget {
  const _AssignmentCard({required this.title, required this.detail, this.chip});

  final String title;
  final String detail;
  final Widget? chip;

  @override
  Widget build(BuildContext context) {
    return Card.outlined(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Row(
          children: [
            Icon(
              LucideIcons.package,
              color: Theme.of(context).colorScheme.primary,
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  _TwoLines(title, detail),
                  if (chip != null) ...[const SizedBox(height: 8), chip!],
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _TwoLines extends StatelessWidget {
  const _TwoLines(this.title, this.detail);

  final String title;
  final String detail;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          title,
          style: theme.textTheme.titleSmall?.copyWith(
            fontWeight: FontWeight.w700,
          ),
        ),
        const SizedBox(height: 4),
        Text(
          detail,
          style: theme.textTheme.bodyMedium?.copyWith(
            color: theme.colorScheme.onSurfaceVariant,
          ),
        ),
      ],
    );
  }
}

class _Failure extends StatelessWidget {
  const _Failure({required this.message, required this.onRetry});

  final String message;
  final VoidCallback? onRetry;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      liveRegion: true,
      child: Card.outlined(
        margin: EdgeInsets.zero,
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: 8,
            runSpacing: 8,
            children: [
              Text(
                message,
                style: TextStyle(color: Theme.of(context).colorScheme.error),
              ),
              OutlinedButton(onPressed: onRetry, child: const Text('Retry')),
            ],
          ),
        ),
      ),
    );
  }
}
