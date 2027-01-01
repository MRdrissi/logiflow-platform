import 'dart:async';

import 'package:flutter/material.dart';

import '../../../deliveries/domain/delivery.dart';
import '../../data/driver_repository.dart';
import '../../domain/driver_history.dart';
import '../../domain/transfer.dart';
import '../driver_labels.dart';
import 'detail_row.dart';
import 'failure_card.dart';
import 'outcome_chip.dart';
import 'stop_view.dart';
import 'timeline_row.dart';
import 'view_header.dart';

/// DRV-08, view B. Read only: it has no action on the delivery.
class HistoryDetailView extends StatefulWidget {
  const HistoryDetailView({
    super.key,
    required this.repository,
    required this.deliveryId,
  });

  final DriverRepository repository;
  final String deliveryId;

  @override
  State<HistoryDetailView> createState() => _HistoryDetailViewState();
}

class _HistoryDetailViewState extends State<HistoryDetailView> {
  HistoryDetails? _details;
  DriverFailure? _failure;

  /// Newest first. They come from another service, which can fail alone.
  List<DeliveryEvent>? _steps;
  DriverFailure? _stepsFailure;
  bool _loading = false;

  @override
  void initState() {
    super.initState();
    unawaited(_load());
  }

  Future<void> _load() async {
    if (_loading) return;
    setState(() {
      _loading = true;
      _failure = null;
      _stepsFailure = null;
    });
    final repository = widget.repository;
    HistoryDetails? details;
    List<DeliveryEvent>? steps;
    DriverFailure? failure;
    DriverFailure? stepsFailure;
    await Future.wait([
      () async {
        try {
          details = await repository.historyDetails(widget.deliveryId);
        } on DriverException catch (error) {
          failure = error.failure;
        }
      }(),
      () async {
        try {
          steps = await repository.deliverySteps(widget.deliveryId);
        } on DriverException catch (error) {
          stepsFailure = error.failure;
        }
      }(),
    ]);
    if (!mounted) return;
    setState(() {
      _loading = false;
      _details = details ?? _details;
      _failure = failure;
      _steps = steps ?? _steps;
      _stepsFailure = stepsFailure;
    });
  }

  @override
  Widget build(BuildContext context) {
    final details = _details;
    final failure = _failure;
    return RefreshIndicator(
      onRefresh: _load,
      child: SingleChildScrollView(
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            ViewHeader(
              title: 'Delivery details',
              subtitle: details == null
                  ? ''
                  : '${dayLabel(details.endedAt.toLocal())} · '
                        '${details.routeReference}',
            ),
            if (failure != null) ...[
              FailureCard(
                message: driverFailureMessage(failure),
                onRetry: _loading ? null : _load,
              ),
              const SizedBox(height: 12),
            ],
            if (details != null)
              ..._content(details)
            else if (failure == null)
              const LinearProgressIndicator(
                semanticsLabel: 'Loading the delivery',
              ),
          ],
        ),
      ),
    );
  }

  List<Widget> _content(HistoryDetails details) {
    final transfer = details.transfer;
    return [
      StopPanel(
        title: '#${details.reference}',
        children: [
          const SizedBox(height: 8),
          Align(
            alignment: Alignment.centerLeft,
            child: OutcomeChip(details.outcome),
          ),
          DetailRow('Pickup', details.pickupCity),
          DetailRow('Drop-off', details.destinationCity),
        ],
      ),
      const SizedBox(height: 12),
      _Timeline(
        details: details,
        steps: _steps,
        failure: _stepsFailure,
        onRetry: _loading ? null : _load,
      ),
      if (transfer != null) ...[
        const SizedBox(height: 12),
        StopPanel(
          title: 'Transfer',
          children: [
            DetailRow('Incident', transfer.incidentReference),
            if (transfer.role == TransferRole.sender)
              DetailRow(
                'Given to',
                '${transfer.to.name} · ${transfer.to.routeReference}',
              )
            else
              DetailRow(
                'Received from',
                '${transfer.from.name} · ${transfer.from.routeReference}',
              ),
            DetailRow('Receipt', stepTimeLabel(transfer.receivedAt)),
          ],
        ),
      ],
      if (details.incidents.isNotEmpty) ...[
        const SizedBox(height: 12),
        StopPanel(
          title: 'Your reports',
          children: [
            for (final incident in details.incidents)
              DetailRow(
                '${incident.reference} · ${reasonLabel(incident.reason)}',
                stepTimeLabel(incident.reportedAt),
              ),
          ],
        ),
      ],
      const SizedBox(height: 16),
      Text(
        'Read only · Contact details hidden',
        textAlign: TextAlign.center,
        style: TextStyle(color: Theme.of(context).colorScheme.onSurfaceVariant),
      ),
    ];
  }
}

class _Timeline extends StatelessWidget {
  const _Timeline({
    required this.details,
    required this.steps,
    required this.failure,
    required this.onRetry,
  });

  final HistoryDetails details;
  final List<DeliveryEvent>? steps;
  final DriverFailure? failure;
  final VoidCallback? onRetry;

  @override
  Widget build(BuildContext context) {
    final visible = [
      for (final step in steps ?? const <DeliveryEvent>[])
        if ((step.occurredAt, deliveryStepLabel(step, details)) case (
          final at?,
          final label?,
        ))
          (at, label),
    ];
    final ended = details.endedAt.toLocal();
    return StopPanel(
      title: 'Delivery timeline',
      children: [
        for (final (at, label) in visible)
          TimelineRow(
            at,
            // The assignment often comes the day before.
            DateUtils.isSameDay(at.toLocal(), ended)
                ? label
                : '$label\n${dayLabel(at.toLocal())}',
          ),
        if (steps != null && visible.isEmpty)
          const Padding(
            padding: EdgeInsets.only(top: 8),
            child: Text('No step is recorded for you.'),
          ),
        if (failure != null)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: FailureCard(
              message: 'Could not load the steps of this delivery.',
              onRetry: onRetry,
            ),
          ),
      ],
    );
  }
}
