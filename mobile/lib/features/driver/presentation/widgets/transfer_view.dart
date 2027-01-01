import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../data/driver_repository.dart';
import '../../domain/driver_route.dart';
import '../../domain/transfer.dart';
import '../driver_labels.dart';
import '../route_controller.dart';
import '../transfer_controller.dart';
import 'detail_row.dart';
import 'failure_card.dart';
import 'incident_link.dart';
import 'notice_card.dart';
import 'status_chip.dart';
import 'stop_view.dart';
import 'timeline_row.dart';
import 'view_header.dart';
import 'view_stop_button.dart';

/// DRV-07, views A (hand over), B (receive) and C (delivery resumed).
class TransferView extends StatefulWidget {
  const TransferView({
    super.key,
    required this.repository,
    required this.deliveryId,
    required this.role,
    required this.route,
    required this.onViewRoute,
    required this.onViewStop,
    required this.onReport,
  });

  final DriverRepository repository;
  final String deliveryId;
  final TransferRole role;
  final RouteController route;
  final VoidCallback onViewRoute;
  final Future<void> Function(RouteStop stop) onViewStop;
  final VoidCallback onReport;

  @override
  State<TransferView> createState() => _TransferViewState();
}

class _TransferViewState extends State<TransferView> {
  late final _controller = TransferController(
    widget.repository,
    widget.deliveryId,
    widget.role,
  );
  late final Timer _timer;
  late final AppLifecycleListener _lifecycle;
  int _seconds = 0;
  bool _received = false;

  @override
  void initState() {
    super.initState();
    _controller.addListener(_onChange);
    unawaited(_controller.refresh());
    // The other driver is waiting next to this one.
    _timer = Timer.periodic(const Duration(seconds: 1), (_) {
      final state = WidgetsBinding.instance.lifecycleState;
      if (state != null && state != AppLifecycleState.resumed) return;
      _seconds++;
      if (_seconds % (_controller.received ? 2 : 5) == 0) {
        unawaited(_controller.check());
      }
    });
    _lifecycle = AppLifecycleListener(onResume: () => _controller.check());
  }

  /// The receipt completes the meeting and changes every arrival time.
  void _onChange() {
    if (!_controller.received || _received) return;
    _received = true;
    unawaited(widget.route.open(null));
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
      listenable: Listenable.merge([_controller, widget.route]),
      builder: (context, _) {
        final transfer = _controller.transfer;
        final failure = _controller.failure;
        final refusal = _controller.refusal;
        return RefreshIndicator(
          onRefresh: _controller.refresh,
          child: SingleChildScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ViewHeader(
                  title: _controller.resumed
                      ? 'Delivery resumed'
                      : widget.role == TransferRole.sender
                      ? 'Hand over parcel'
                      : 'Receive parcel',
                  subtitle: transfer == null
                      ? ''
                      : '${transfer.incidentReference} · '
                            '#${transfer.deliveryReference}',
                ),
                if (failure != null) ...[
                  FailureCard(
                    message: driverFailureMessage(failure),
                    onRetry: _controller.loading ? null : _controller.refresh,
                  ),
                  const SizedBox(height: 12),
                ],
                if (refusal != null) ...[
                  FailureCard(
                    message: driverFailureMessage(refusal),
                    canRetry: false,
                    onRetry: null,
                  ),
                  const SizedBox(height: 12),
                ],
                if (_controller.ended)
                  ..._end(transfer)
                else if (transfer != null)
                  ...(_controller.resumed
                      ? _resumption(transfer)
                      : _exchange(transfer))
                else if (failure == null)
                  const LinearProgressIndicator(
                    semanticsLabel: 'Loading the transfer',
                  ),
              ],
            ),
          ),
        );
      },
    );
  }

  /// The transfer left the list of this driver.
  List<Widget> _end(Transfer? transfer) {
    final sent = widget.role == TransferRole.sender;
    return [
      NoticeCard(
        icon: sent ? LucideIcons.packageCheck : LucideIcons.triangleAlert,
        title: sent ? 'Handoff complete' : 'Transfer removed',
        detail: sent
            ? '${transfer?.to?.name ?? 'The other driver'} has the parcel. '
                  'It is no longer in your care.'
            : 'You no longer have to receive this parcel.',
        color: sent ? AppTheme.success : AppTheme.warning,
        background: sent
            ? AppTheme.successContainer
            : AppTheme.warningContainer,
      ),
      const SizedBox(height: 20),
      FilledButton(
        onPressed: widget.onViewRoute,
        child: const Text('View route'),
      ),
    ];
  }

  /// Views A and B.
  List<Widget> _exchange(Transfer transfer) {
    final sending = widget.role == TransferRole.sender;
    final confirming = _controller.confirming;
    final from = transfer.from;
    final to = transfer.to;
    final meetingPoint = transfer.meetingPoint;
    final handoff = meetingPoint == null
        ? 'The place of the handoff is not known yet.'
        : 'Handoff: ${addressLabel(meetingPoint)}';
    final (title, detail) = switch (transfer.status) {
      TransferStatus.awaitingDriver => (
        'Searching for another driver',
        'Keep the parcel until handoff.',
      ),
      TransferStatus.awaitingHandover => (
        sending ? 'Outgoing parcel' : 'Incoming parcel',
        handoff,
      ),
      TransferStatus.awaitingReceipt when sending => (
        'Handover confirmed',
        'The parcel stays in your care until ${to!.firstName} confirms the '
            'receipt.',
      ),
      TransferStatus.awaitingReceipt => ('Incoming parcel', handoff),
      TransferStatus.completed => (
        'Receipt confirmed',
        'You have the parcel. The delivery resumes in a moment.',
      ),
    };
    final hint = switch (transfer.status) {
      TransferStatus.awaitingHandover when sending =>
        'Confirm only after handing it to ${to!.firstName}.',
      TransferStatus.awaitingHandover =>
        '${from.firstName} confirms the handover first.',
      TransferStatus.awaitingReceipt when !sending =>
        'Confirm only with the parcel in hand.',
      _ => null,
    };
    return [
      NoticeCard(
        icon: LucideIcons.arrowRightLeft,
        title: title,
        detail: detail,
        color: AppTheme.warning,
        background: AppTheme.warningContainer,
      ),
      const SizedBox(height: 12),
      _ParcelCard(transfer),
      const SizedBox(height: 20),
      if (hint != null) ...[
        StopHint(hint),
        FilledButton(
          onPressed: _controller.canConfirm && !confirming
              ? _controller.confirm
              : null,
          child: Text(
            confirming
                ? 'Confirming...'
                : sending
                ? 'Confirm handover'
                : 'Confirm receipt',
          ),
        ),
      ],
      if (transfer.status != TransferStatus.completed) ...[
        const SizedBox(height: 8),
        IncidentLink(onPressed: widget.onReport),
      ],
    ];
  }

  /// View C.
  List<Widget> _resumption(Transfer transfer) {
    final route = widget.route.route;
    final next = widget.route.failure == null ? route?.nextStop : null;
    final destination = route?.stops
        .where(
          (stop) =>
              stop.deliveryId == widget.deliveryId &&
              stop.type != StopType.pickup,
        )
        .firstOrNull;
    final resumption = _controller.resumption;
    final arrival = resumption?.estimatedArrivalAt;
    final delay = resumption?.delayMinutes ?? 0;
    return [
      NoticeCard(
        icon: LucideIcons.packageCheck,
        title: 'Handoff complete',
        detail: 'Delivery resumed ${momentLabel(transfer.resumedAt!)}.',
        color: AppTheme.success,
        background: AppTheme.successContainer,
      ),
      const SizedBox(height: 12),
      StopPanel(
        title: '${transfer.to!.routeReference} · ${transfer.to!.name}',
        children: [
          // The client reads the same resumption in the tracking.
          TimelineRow(transfer.resumedAt!, 'Client tracking updated'),
          TimelineRow(transfer.receivedAt!, 'Receipt confirmed'),
          if (transfer.handedOverAt case final handedOverAt?)
            TimelineRow(handedOverAt, 'Handover confirmed'),
        ],
      ),
      if (destination != null) ...[
        const SizedBox(height: 12),
        StopPanel(
          title: addressLabel(destination.address),
          children: [
            if (delay > 0) ...[
              const SizedBox(height: 8),
              Align(
                alignment: Alignment.centerLeft,
                child: StatusChip(
                  '$delay min late',
                  color: AppTheme.warning,
                  background: AppTheme.warningContainer,
                ),
              ),
            ],
            // Nothing was agreed with the sender for a return.
            if (destination.type == StopType.parcelReturn)
              const DetailRow('Next step', 'Return to sender')
            else
              DetailRow('Time window', windowLabel(destination.timeWindow)),
            if (arrival != null) DetailRow('New ETA', clockLabel(arrival)),
          ],
        ),
      ],
      const SizedBox(height: 20),
      if (next != null)
        ViewStopButton(
          stop: next,
          onViewStop: widget.onViewStop,
          label: 'View next stop',
        )
      else
        FilledButton(
          onPressed: widget.onViewRoute,
          child: const Text('View route'),
        ),
    ];
  }
}

class _ParcelCard extends StatelessWidget {
  const _ParcelCard(this.transfer);

  final Transfer transfer;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final to = transfer.to;
    final handedOverAt = transfer.handedOverAt;
    return StopPanel(
      title: 'Parcel details',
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
        DetailRow('Contents', parcelLabel(transfer.parcel)),
        DetailRow(
          'From',
          '${transfer.from.name} · ${transfer.from.routeReference}',
        ),
        if (to != null) DetailRow('To', '${to.name} · ${to.routeReference}'),
        DetailRow(
          'Handover',
          handedOverAt == null
              ? 'Awaiting transfer'
              : '${transfer.from.firstName} confirmed '
                    '${momentLabel(handedOverAt)}',
        ),
      ],
    );
  }
}
