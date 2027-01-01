import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../data/driver_repository.dart';
import '../../domain/driver_route.dart';
import '../../domain/incident.dart';
import '../../domain/mission.dart';
import '../driver_labels.dart';
import '../route_controller.dart';
import 'detail_row.dart';
import 'failure_card.dart';
import 'notice_card.dart';
import 'stop_view.dart';
import 'view_header.dart';
import 'view_stop_button.dart';

/// DRV-06, view C. Only leads to the return stop: nothing closes the delivery.
class ReturnRequiredView extends StatefulWidget {
  const ReturnRequiredView({
    super.key,
    required this.repository,
    required this.deliveryId,
    required this.route,
    required this.onClosed,
    required this.onViewRoute,
    required this.onViewStop,
  });

  final DriverRepository repository;
  final String deliveryId;
  final RouteController route;

  /// The driver no longer has this return.
  final ValueChanged<Mission> onClosed;
  final VoidCallback onViewRoute;
  final Future<void> Function(RouteStop stop) onViewStop;

  @override
  State<ReturnRequiredView> createState() => _ReturnRequiredViewState();
}

class _ReturnRequiredViewState extends State<ReturnRequiredView> {
  late final Timer _timer;
  Mission? _mission;

  /// The incident that led to the return. Null after a transfer, because another
  /// driver reported it.
  Incident? _incident;
  DriverFailure? _failure;
  bool _loading = false;
  int _seconds = 0;

  @override
  void initState() {
    super.initState();
    unawaited(_load());
    unawaited(widget.route.open(null));
    _timer = Timer.periodic(const Duration(seconds: 1), (_) {
      final state = WidgetsBinding.instance.lifecycleState;
      if (state != null && state != AppLifecycleState.resumed) return;
      // The route gets its return within seconds.
      if (++_seconds % (_stop == null ? 2 : 30) == 0) {
        unawaited(widget.route.check());
      }
      if (_seconds % 30 == 0) unawaited(_load(silent: true));
    });
  }

  @override
  void dispose() {
    _timer.cancel();
    super.dispose();
  }

  Future<void> _load({bool silent = false}) async {
    if (_loading) return;
    setState(() {
      _loading = true;
      if (!silent) _failure = null;
    });
    DriverFailure? failure;
    try {
      final mission = await widget.repository.mission(widget.deliveryId);
      if (!mounted) return;
      if (!mission.isReturning) {
        widget.onClosed(mission);
        return;
      }
      final incidents = await widget.repository.incidents(
        size: 10,
        deliveryId: widget.deliveryId,
      );
      _mission = mission;
      _incident = incidents
          .where((i) => i.step(IncidentStepType.returnPlanned) != null)
          .firstOrNull;
      _failure = null;
    } on DriverException catch (error) {
      failure = error.failure;
    }
    if (!mounted) return;
    setState(() {
      _loading = false;
      if (failure != null && !(silent && failure.isTemporary)) {
        _failure = failure;
      }
    });
  }

  RouteStop? get _stop => widget.route.route?.stops
      .where(
        (stop) =>
            stop.deliveryId == widget.deliveryId &&
            stop.type == StopType.parcelReturn &&
            stop.status != StopStatus.completed,
      )
      .firstOrNull;

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: widget.route,
      builder: (context, _) {
        final mission = _mission;
        final failure = _failure ?? widget.route.failure;
        return RefreshIndicator(
          onRefresh: _refresh,
          child: SingleChildScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ViewHeader(
                  title: 'Return required',
                  subtitle: [
                    ?_incident?.reference,
                    if (mission != null) '#${mission.reference}',
                  ].join(' · '),
                ),
                if (failure != null) ...[
                  FailureCard(
                    message: driverFailureMessage(failure),
                    onRetry: _loading ? null : _refresh,
                  ),
                  const SizedBox(height: 12),
                ],
                if (mission != null)
                  ..._content(readOnly: failure != null)
                else if (failure == null)
                  const LinearProgressIndicator(
                    semanticsLabel: 'Loading the return',
                  ),
              ],
            ),
          ),
        );
      },
    );
  }

  Future<void> _refresh() => Future.wait([_load(), widget.route.refresh()]);

  List<Widget> _content({required bool readOnly}) {
    final reason = _incident?.reason;
    final attempts = _incident
        ?.step(IncidentStepType.attemptsExhausted)
        ?.attempt;
    final stop = _stop;
    return [
      NoticeCard(
        icon: LucideIcons.undo2,
        title: reason == null ? 'Parcel not delivered' : reasonLabel(reason),
        detail: switch (attempts) {
          null => 'The parcel goes back to its sender.',
          1 => 'No other attempt is possible today.',
          _ => 'Second attempt unsuccessful.',
        },
        color: AppTheme.warning,
        background: AppTheme.warningContainer,
      ),
      const SizedBox(height: 12),
      StopPanel(
        title: 'Return instructions',
        children: [
          if (attempts != null) DetailRow('Attempts', '$attempts of 2'),
          // The server refuses a shorter wait.
          if (reason?.isAbsence == true)
            const DetailRow('Last wait', 'At least 10 minutes'),
          if (stop != null)
            DetailRow('Return point', addressLabel(stop.address)),
          const DetailRow('Parcel', 'Still on board'),
        ],
      ),
      const SizedBox(height: 20),
      if (stop == null)
        const StopHint('Updating your route...')
      else if (stop.status == StopStatus.next)
        const StopHint('Return the parcel before closure.')
      else
        const StopHint(
          'Your other stops come first. Keep the parcel on board.',
        ),
      if (stop?.status == StopStatus.next && !readOnly)
        ViewStopButton(
          stop: stop!,
          onViewStop: widget.onViewStop,
          label: 'View return stop',
        )
      else
        FilledButton(
          onPressed: widget.onViewRoute,
          child: const Text('View route'),
        ),
    ];
  }
}
