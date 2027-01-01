import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../data/driver_repository.dart';
import '../../domain/driver_route.dart';
import '../../domain/incident.dart';
import '../../domain/mission.dart';
import '../driver_labels.dart';
import '../incident_report_controller.dart';
import 'failure_card.dart';
import 'stop_view.dart';
import 'view_header.dart';

/// DRV-06, view A. The driver describes the facts: the system decides.
class IncidentReportView extends StatefulWidget {
  const IncidentReportView({
    super.key,
    required this.repository,
    required this.deliveryId,
    required this.driverName,
    required this.readPosition,
    required this.onReported,
    required this.onCancel,
  });

  final DriverRepository repository;

  /// The delivery on screen when the report was opened. Null from the route.
  final String? deliveryId;
  final String? driverName;
  final Future<DevicePosition?> Function() readPosition;
  final ValueChanged<Incident> onReported;
  final VoidCallback onCancel;

  @override
  State<IncidentReportView> createState() => _IncidentReportViewState();
}

class _IncidentReportViewState extends State<IncidentReportView> {
  /// Value of the list for the whole route.
  static const _wholeRoute = '';

  late final _controller = IncidentReportController(widget.repository);
  late final Timer _timer;
  final _details = TextEditingController();
  late String? _target = widget.deliveryId;
  IncidentReason? _reason;
  DevicePosition? _position;
  bool _locating = false;
  bool _positionRefused = false;
  int _seconds = 0;

  @override
  void initState() {
    super.initState();
    unawaited(_load());
    _timer = Timer.periodic(const Duration(seconds: 1), (_) {
      if (++_seconds % 5 == 0 && _reason != null && _blocked != null) {
        unawaited(_controller.check());
      }
      // The wait after an arrival goes on.
      if (_reason?.isAbsence == true) setState(() {});
    });
  }

  Future<void> _load() async {
    await _controller.load();
    if (!mounted) return;
    setState(() => _target ??= _controller.route == null ? null : _wholeRoute);
  }

  @override
  void dispose() {
    _timer.cancel();
    _controller.dispose();
    _details.dispose();
    super.dispose();
  }

  Mission? get _mission => _controller.missions
      ?.where((mission) => mission.deliveryId == _target)
      .firstOrNull;

  List<IncidentReason> get _reasons {
    if (_target == _wholeRoute) {
      return _controller.route == null ? const [] : IncidentReason.onRoute;
    }
    final mission = _mission;
    return mission == null
        ? const []
        : IncidentReason.at(_controller.stopOf(mission));
  }

  /// Why this reason cannot be reported yet. The server checks the same rules.
  String? get _blocked {
    final mission = _mission;
    if (mission == null ||
        _reason == null ||
        _reason == IncidentReason.other ||
        _controller.stopOf(mission) == null) {
      return null;
    }
    final arrival = _controller.arrivalOf(mission);
    if (arrival == null) {
      return 'You can report this once your arrival is recorded.';
    }
    final from = arrival.add(IncidentReportController.absenceWait);
    final left = from.difference(DateTime.now());
    return _reason!.isAbsence && left > Duration.zero
        ? 'Wait until ${clockLabel(from)} before reporting an absence '
              '(${countdownLabel(left)} left).'
        : null;
  }

  Future<void> _locate() async {
    setState(() => _locating = true);
    final position = await widget.readPosition();
    if (!mounted) return;
    setState(() {
      _locating = false;
      _position = position;
      _positionRefused = position == null;
    });
  }

  Future<void> _submit() async {
    FocusScope.of(context).unfocus();
    final incident = await _controller.send(
      IncidentReport(
        deliveryId: _target == _wholeRoute ? null : _target,
        reason: _reason!,
        description: _details.text,
        position: _position,
      ),
    );
    if (incident != null && mounted) widget.onReported(incident);
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: Listenable.merge([_controller, _details]),
      builder: (context, _) {
        final failure = _controller.failure;
        final loaded = _controller.missions != null;
        return SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              ViewHeader(
                title: 'Report an incident',
                subtitle: [
                  ?_controller.route?.reference,
                  ?widget.driverName,
                ].join(' · '),
              ),
              if (failure != null) ...[
                FailureCard(
                  message: _controller.uncertain
                      ? 'No answer was received. Your report may be recorded: '
                            'submit it again to be sure.'
                      : driverFailureMessage(failure),
                  canRetry: !loaded,
                  onRetry: _controller.loading ? null : _load,
                ),
                const SizedBox(height: 12),
              ],
              if (loaded)
                ..._form()
              else if (failure == null)
                const LinearProgressIndicator(
                  semanticsLabel: 'Loading your route',
                ),
            ],
          ),
        );
      },
    );
  }

  List<Widget> _form() {
    final missions = _controller.missions!;
    final hasRoute = _controller.route != null;
    final reasons = _reasons;
    final reason = reasons.contains(_reason) ? _reason : null;
    final blocked = reason == null ? null : _blocked;
    final missing =
        reason == IncidentReason.other && _details.text.trim().isEmpty;
    final locked = _controller.sending || _controller.uncertain;
    if (missions.isEmpty && !hasRoute) {
      return [
        const Text('You have no route and no open assignment.'),
        const SizedBox(height: 20),
        OutlinedButton(onPressed: widget.onCancel, child: const Text('Cancel')),
      ];
    }
    return [
      DropdownButtonFormField<String>(
        // A field keeps its value: another list needs another field.
        key: ValueKey('$hasRoute ${missions.map((m) => m.deliveryId).join()}'),
        initialValue: _target == _wholeRoute && hasRoute || _mission != null
            ? _target
            : null,
        isExpanded: true,
        decoration: const InputDecoration(
          labelText: 'Affected operations',
          border: OutlineInputBorder(),
        ),
        items: [
          if (hasRoute)
            const DropdownMenuItem(
              value: _wholeRoute,
              child: Text('Entire route'),
            ),
          for (final mission in missions)
            DropdownMenuItem(
              value: mission.deliveryId,
              child: Text(
                [
                  '#${mission.reference}',
                  if (_controller.stopOf(mission) case final StopType stop)
                    stopLabel(stop),
                ].join(' · '),
                overflow: TextOverflow.ellipsis,
              ),
            ),
        ],
        onChanged: locked
            ? null
            : (target) => setState(() {
                _target = target;
                if (!_reasons.contains(_reason)) _reason = null;
              }),
      ),
      const SizedBox(height: 16),
      DropdownButtonFormField<IncidentReason>(
        key: ValueKey('$_target ${reasons.map((r) => r.code).join()}'),
        initialValue: reason,
        isExpanded: true,
        decoration: const InputDecoration(
          labelText: 'Incident type',
          border: OutlineInputBorder(),
        ),
        items: [
          for (final reason in reasons)
            DropdownMenuItem(value: reason, child: Text(reasonLabel(reason))),
        ],
        onChanged: locked ? null : (reason) => setState(() => _reason = reason),
      ),
      const SizedBox(height: 16),
      TextField(
        controller: _details,
        enabled: !locked,
        minLines: 3,
        maxLines: 6,
        maxLength: IncidentReport.maxDescription,
        decoration: InputDecoration(
          labelText: 'Details',
          helperText: reason == IncidentReason.other ? 'Required' : 'Optional',
          alignLabelWithHint: true,
          border: const OutlineInputBorder(),
        ),
      ),
      const SizedBox(height: 8),
      _PositionRow(
        attached: _position != null,
        refused: _positionRefused,
        locating: _locating,
        onLocate: locked ? null : _locate,
        onRemove: locked ? null : () => setState(() => _position = null),
      ),
      const SizedBox(height: 20),
      if (reason == IncidentReason.vehicleBreakdown)
        const StopHint(
          'Your route stops and your shift ends. Other drivers take over your '
          'deliveries, near your position or your last stop.',
        ),
      if (blocked != null) StopHint(blocked),
      FilledButton(
        onPressed:
            reason == null ||
                missing ||
                blocked != null ||
                _locating ||
                _controller.sending
            ? null
            : _submit,
        child: Text(
          _controller.sending ? 'Submitting report...' : 'Submit report',
        ),
      ),
      const SizedBox(height: 8),
      OutlinedButton(
        onPressed: _controller.sending ? null : widget.onCancel,
        child: const Text('Cancel'),
      ),
    ];
  }
}

/// The position is never read before the driver asks for it.
class _PositionRow extends StatelessWidget {
  const _PositionRow({
    required this.attached,
    required this.refused,
    required this.locating,
    required this.onLocate,
    required this.onRemove,
  });

  final bool attached;
  final bool refused;
  final bool locating;
  final VoidCallback? onLocate;
  final VoidCallback? onRemove;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Icon(
              LucideIcons.mapPin,
              size: 20,
              color: Theme.of(context).colorScheme.primary,
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Semantics(
                liveRegion: true,
                child: Text(
                  attached
                      ? 'Your current position is attached.'
                      : refused
                      ? 'Your position is not available. You can still report.'
                      : 'No position attached.',
                ),
              ),
            ),
          ],
        ),
        TextButton(
          onPressed: locating
              ? null
              : attached
              ? onRemove
              : onLocate,
          child: Text(
            locating
                ? 'Locating...'
                : attached
                ? 'Remove my position'
                : 'Add my position',
          ),
        ),
      ],
    );
  }
}
