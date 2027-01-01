import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../data/driver_repository.dart';
import '../../domain/incident.dart';
import '../driver_labels.dart';
import '../incident_controller.dart';
import 'failure_card.dart';
import 'notice_card.dart';
import 'stop_view.dart';
import 'timeline_row.dart';
import 'view_header.dart';

/// DRV-06, view B. What the system decided, and the parcels to keep.
class IncidentView extends StatefulWidget {
  const IncidentView({
    super.key,
    required this.repository,
    required this.incident,
    required this.onViewRoute,
    required this.onViewReturn,
    required this.onViewTransfer,
  });

  final DriverRepository repository;
  final Incident incident;
  final VoidCallback onViewRoute;

  /// Receives the delivery to bring back.
  final ValueChanged<String> onViewReturn;

  /// Receives the delivery to give to another driver.
  final ValueChanged<String> onViewTransfer;

  @override
  State<IncidentView> createState() => _IncidentViewState();
}

class _IncidentViewState extends State<IncidentView> {
  /// The system decides within seconds. Without any decision by then, such as for
  /// a disagreement during a transfer, the report changes nothing.
  static const _decisionDelay = 60;

  late final _controller = IncidentController(
    widget.repository,
    widget.incident,
  );
  late final Timer _timer;
  late final AppLifecycleListener _lifecycle;
  int _seconds = 0;

  bool get _awaitsDecision =>
      _controller.undecided &&
      DateTime.now().difference(_controller.incident.reportedAt).inSeconds <
          _decisionDelay;

  @override
  void initState() {
    super.initState();
    unawaited(_controller.refresh());
    _timer = Timer.periodic(const Duration(seconds: 1), (_) {
      final state = WidgetsBinding.instance.lifecycleState;
      if (state != null && state != AppLifecycleState.resumed) return;
      if (++_seconds % (_awaitsDecision ? 2 : 30) == 0) {
        unawaited(_controller.check());
      }
    });
    _lifecycle = AppLifecycleListener(onResume: () => _controller.check());
  }

  @override
  void dispose() {
    _timer.cancel();
    _lifecycle.dispose();
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: _controller,
      builder: (context, _) {
        final incident = _controller.incident;
        final failure = _controller.failure;
        final inCare = _controller.inCare ?? const [];
        final returning =
            incident.lastStep.type == IncidentStepType.returnPlanned &&
            inCare.isNotEmpty;
        return RefreshIndicator(
          onRefresh: _controller.refresh,
          child: SingleChildScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ViewHeader(
                  title: 'Incident details',
                  subtitle:
                      '${incident.reference} · ${incident.routeReference}',
                ),
                if (failure != null) ...[
                  FailureCard(
                    message: driverFailureMessage(failure),
                    onRetry: _controller.loading ? null : _controller.refresh,
                  ),
                  const SizedBox(height: 12),
                ],
                _notice(incident, inCare),
                const SizedBox(height: 12),
                _Timeline(incident),
                for (final operation in inCare) ...[
                  const SizedBox(height: 12),
                  _InCareCard(incident, operation),
                ],
                const SizedBox(height: 20),
                if (returning)
                  FilledButton(
                    onPressed: () =>
                        widget.onViewReturn(inCare.first.deliveryId),
                    child: const Text('View return'),
                  )
                else ...[
                  for (final operation in inCare)
                    if (_replacement(incident, operation) != null)
                      Padding(
                        padding: const EdgeInsets.only(bottom: 8),
                        child: FilledButton(
                          onPressed: () =>
                              widget.onViewTransfer(operation.deliveryId),
                          child: Text(
                            inCare.length == 1
                                ? 'View handoff'
                                : 'View handoff of '
                                      '#${operation.deliveryReference}',
                          ),
                        ),
                      ),
                  OutlinedButton(
                    onPressed: widget.onViewRoute,
                    child: const Text('View route'),
                  ),
                ],
              ],
            ),
          ),
        );
      },
    );
  }

  Widget _notice(Incident incident, List<IncidentOperation> inCare) {
    final last = incident.lastStep;
    final colors = Theme.of(context).colorScheme;
    final warning = (AppTheme.warning, AppTheme.warningContainer);
    final neutral = (colors.onPrimaryContainer, colors.primaryContainer);
    final (icon, title, detail, (color, background)) = switch (last.type) {
      _ when incident.reason == IncidentReason.vehicleBreakdown => (
        LucideIcons.triangleAlert,
        'Route interrupted',
        inCare.isEmpty
            ? 'Other drivers take over your deliveries.'
            : 'Keep the parcel until handoff.',
        warning,
      ),
      IncidentStepType.attemptRescheduled => (
        LucideIcons.clock,
        reasonLabel(incident.reason),
        last.nextAttemptAt == null
            ? 'Another attempt is planned.'
            : 'Come back from ${clockLabel(last.nextAttemptAt!)}. '
                  'Your route is updated.',
        warning,
      ),
      IncidentStepType.attemptsExhausted => (
        LucideIcons.triangleAlert,
        reasonLabel(incident.reason),
        'No other attempt is possible. The system decides what follows.',
        warning,
      ),
      IncidentStepType.returnPlanned => (
        LucideIcons.undo2,
        'Return required',
        'Keep the parcel until you give it back to the sender.',
        warning,
      ),
      IncidentStepType.deliveryFailed => (
        LucideIcons.packageX,
        'Delivery closed',
        'The system closed this delivery as failed.',
        warning,
      ),
      _ when _awaitsDecision => (
        LucideIcons.clock,
        'Report received',
        'Stay here: the system is updating your route.',
        neutral,
      ),
      _ => (
        LucideIcons.check,
        'Report recorded',
        'Your route does not change. The administration can read your report.',
        neutral,
      ),
    };
    return NoticeCard(
      icon: icon,
      title: title,
      detail: detail,
      color: color,
      background: background,
    );
  }
}

/// The driver who will receive this parcel. Null while none is found.
String? _replacement(Incident incident, IncidentOperation operation) => incident
    .timeline
    .where(
      (step) =>
          step.type == IncidentStepType.transferAssigned &&
          step.deliveryId == operation.deliveryId,
    )
    .lastOrNull
    ?.driverName;

/// Newest first, as in the SFD.
class _Timeline extends StatelessWidget {
  const _Timeline(this.incident);

  final Incident incident;

  @override
  Widget build(BuildContext context) {
    final muted = TextStyle(
      color: Theme.of(context).colorScheme.onSurfaceVariant,
    );
    final description = incident.description;
    final several = incident.operations.length > 1;
    return StopPanel(
      title: reasonLabel(incident.reason),
      children: [
        if (description != null) ...[
          const SizedBox(height: 4),
          Text(description, style: muted),
        ],
        for (final step in incident.timeline.reversed)
          TimelineRow(
            step.occurredAt,
            [
              incidentStepLabel(step, incident.reason),
              if (several)
                for (final operation in incident.operations)
                  if (operation.deliveryId == step.deliveryId)
                    '#${operation.deliveryReference}',
            ].join('\n'),
          ),
      ],
    );
  }
}

class _InCareCard extends StatelessWidget {
  const _InCareCard(this.incident, this.operation);

  final Incident incident;
  final IncidentOperation operation;

  @override
  Widget build(BuildContext context) {
    final driver = _replacement(incident, operation);
    return StopPanel(
      title: 'In your care',
      children: [
        const SizedBox(height: 4),
        Text('#${operation.deliveryReference}'),
        if (incident.reason == IncidentReason.vehicleBreakdown) ...[
          const SizedBox(height: 8),
          Text(
            driver == null
                ? 'Stay with the parcel: another driver is being searched.'
                : 'Wait for $driver to take the parcel.',
          ),
        ],
      ],
    );
  }
}
