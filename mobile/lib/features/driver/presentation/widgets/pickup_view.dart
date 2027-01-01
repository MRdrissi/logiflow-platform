import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:url_launcher/url_launcher.dart';

import '../../../../core/theme/app_theme.dart';
import '../../../../core/widgets/phone_call.dart';
import '../../../deliveries/domain/delivery.dart';
import '../../data/driver_repository.dart';
import '../../domain/driver_route.dart';
import '../../domain/mission.dart';
import '../../domain/pickup.dart';
import '../driver_labels.dart';
import '../pickup_controller.dart';
import '../route_controller.dart';
import 'detail_row.dart';
import 'failure_card.dart';
import 'incident_link.dart';
import 'notice_card.dart';
import 'status_chip.dart';
import 'view_stop_button.dart';

/// DRV-04, views A (departure), B (parcel check) and C (code of the sender).
/// The server gives the current step, apart from the check of the parcel.
class PickupView extends StatefulWidget {
  const PickupView({
    super.key,
    required this.repository,
    required this.stop,
    required this.route,
    required this.onClosed,
    required this.onViewRoute,
    required this.onViewStop,
    this.open = launchUrl,
  });

  final DriverRepository repository;
  final RouteStop stop;
  final RouteController route;

  /// The client cancelled, or the system took the mission back or closed it.
  final ValueChanged<Mission> onClosed;
  final VoidCallback onViewRoute;
  final Future<void> Function(RouteStop stop) onViewStop;
  final Future<bool> Function(Uri uri) open;

  @override
  State<PickupView> createState() => _PickupViewState();
}

class _PickupViewState extends State<PickupView> {
  late final PickupController _controller;
  late final Timer _timer;
  late final AppLifecycleListener _lifecycle;
  final _code = TextEditingController();
  int _seconds = 0;
  bool _parcelMatches = false;
  bool _checked = false;

  @override
  void initState() {
    super.initState();
    _controller = PickupController(widget.repository, widget.stop.deliveryId)
      ..addListener(_onChange);
    unawaited(_controller.refresh());
    _timer = Timer.periodic(const Duration(seconds: 1), (_) => _tick());
    _lifecycle = AppLifecycleListener(onResume: () => _controller.check());
  }

  void _onChange() {
    final mission = _controller.mission;
    if (mission != null && (mission.isRemoved || mission.isClosed)) {
      _controller.removeListener(_onChange);
      widget.onClosed(mission);
    }
  }

  /// The system answers a departure, then updates the route, within seconds.
  void _tick() {
    final state = WidgetsBinding.instance.lifecycleState;
    if (state != null && state != AppLifecycleState.resumed) return;
    _seconds++;
    if (_controller.collected) {
      if (_seconds.isEven && _routeStop?.status != StopStatus.completed) {
        unawaited(widget.route.check());
      }
      return;
    }
    if (_seconds % (_controller.awaitsDeparture ? 2 : 30) == 0) {
      unawaited(_controller.check());
    }
    // The remaining time of the code.
    if (_checked) setState(() {});
  }

  @override
  void dispose() {
    _timer.cancel();
    _lifecycle.dispose();
    _controller.dispose();
    _code.dispose();
    super.dispose();
  }

  RouteStop? get _routeStop => widget.route.route?.stops
      .where(
        (stop) =>
            stop.deliveryId == widget.stop.deliveryId &&
            stop.type == StopType.pickup,
      )
      .firstOrNull;

  Future<void> _confirm() async {
    FocusScope.of(context).unfocus();
    await _controller.confirm(_code.text);
    if (!mounted) return;
    if (_controller.collected) {
      _code.clear();
      unawaited(widget.route.check());
    } else if (_controller.failure != DriverFailure.network) {
      // After a lost answer, the same code can be sent again.
      _code.clear();
    }
  }

  Future<void> _resend() async {
    await _controller.resend();
    if (mounted) _code.clear();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return ListenableBuilder(
      listenable: Listenable.merge([_controller, widget.route]),
      builder: (context, _) {
        final mission = _controller.mission;
        final pickup = _controller.pickup;
        final failure = _controller.failure;
        final title = _controller.collected
            ? 'Pickup complete'
            : !_controller.arrived
            ? 'Pickup details'
            : _checked
            ? 'Confirm pickup'
            : 'Check pickup';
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
                  _subtitle,
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
                const SizedBox(height: 12),
                if (failure != null) ...[
                  FailureCard(
                    message: driverFailureMessage(failure),
                    canRetry: pickup == null || failure.isTemporary,
                    onRetry: _controller.loading || _controller.command != null
                        ? null
                        : _controller.refresh,
                  ),
                  const SizedBox(height: 12),
                ],
                if (mission != null && pickup != null)
                  ..._content(mission, pickup)
                else if (failure == null)
                  const LinearProgressIndicator(
                    semanticsLabel: 'Loading the pickup',
                  ),
              ],
            ),
          ),
        );
      },
    );
  }

  String get _subtitle {
    final route = widget.route.route;
    final stop = _routeStop;
    return [
      '#${widget.stop.deliveryReference}',
      if (route != null && stop != null) ...[
        route.reference,
        'Stop ${route.stops.indexOf(stop) + 1} of ${route.totalStops}',
      ],
    ].join(' · ');
  }

  List<Widget> _content(Mission mission, Pickup pickup) {
    if (_controller.collected) return _collected(pickup);
    return [
      if (!_controller.arrived)
        ..._details(mission, pickup)
      else if (!_checked)
        ..._check(pickup)
      else
        ..._codeEntry(pickup),
      const SizedBox(height: 8),
      const IncidentLink(),
    ];
  }

  // View A, before and after the departure.
  List<Widget> _details(Mission mission, Pickup pickup) {
    final command = _controller.command;
    final departed = _controller.departed;
    final awaiting = _controller.awaitsDeparture;
    final nextAttempt = mission.nextAttemptAt;
    final tooEarly = nextAttempt != null && nextAttempt.isAfter(DateTime.now());
    return [
      _DetailsCard(
        stop: widget.stop,
        pickup: pickup,
        // The delivery service can answer before the mission is updated.
        status: departed ? DeliveryStatus.pickingUp : pickup.status,
        onCall: () =>
            callNumber(context, pickup.contact!.phoneNumber, widget.open),
      ),
      const SizedBox(height: 20),
      if (departed) ...[
        const _Hint('Your arrival sends a code to the sender by SMS.'),
        FilledButton(
          onPressed: command == null ? _controller.arrive : null,
          child: Text(
            command == PickupCommand.arrive
                ? 'Recording your arrival...'
                : 'Arrived at pickup',
          ),
        ),
      ] else ...[
        if (awaiting)
          const _Hint('Waiting for confirmation. Do not leave yet.')
        else if (tooEarly)
          _Hint('Next attempt from ${clockLabel(nextAttempt)}.'),
        FilledButton(
          onPressed: command == null && !awaiting && !tooEarly
              ? _controller.start
              : null,
          child: Text(
            awaiting || command == PickupCommand.start
                ? 'Starting pickup...'
                : 'Start pickup',
          ),
        ),
      ],
    ];
  }

  // View B.
  List<Widget> _check(Pickup pickup) {
    final parcel = pickup.parcel;
    return [
      NoticeCard(
        icon: LucideIcons.mapPinCheck,
        title: 'Arrived ${momentLabel(pickup.arrivedAt!)}',
        detail: 'A code was sent to the sender.',
        color: AppTheme.success,
        background: AppTheme.successContainer,
      ),
      const SizedBox(height: 12),
      _Panel(
        title: 'Check the parcel',
        children: [
          DetailRow('Category', categoryLabel(parcel.category)),
          DetailRow('Content', parcel.description),
          DetailRow('Weight', '${numberLabel(parcel.weightKg)} kg'),
          DetailRow('Dimensions', dimensionsLabel(parcel)),
          DetailRow('Handling', parcel.fragile ? 'Fragile' : 'Standard'),
        ],
      ),
      const SizedBox(height: 12),
      CheckboxListTile(
        value: _parcelMatches,
        onChanged: (value) => setState(() => _parcelMatches = value == true),
        controlAffinity: ListTileControlAffinity.leading,
        contentPadding: EdgeInsets.zero,
        title: const Text('Parcel matches the details'),
      ),
      const SizedBox(height: 8),
      FilledButton(
        onPressed: _parcelMatches
            ? () => setState(() => _checked = true)
            : null,
        child: const Text('Continue to code'),
      ),
    ];
  }

  // View C. The time left is indicative: only the server refuses a code.
  List<Widget> _codeEntry(Pickup pickup) {
    final code = pickup.code;
    final command = _controller.command;
    final idle = command == null;
    final now = DateTime.now();
    final blocked = code == null || code.attemptsLeft == 0;
    final expired = code == null || !code.expiresAt.isAfter(now);
    final resendIn = code == null
        ? Duration.zero
        : code.resendAt.difference(now);
    final canResend = code != null && code.resendsLeft > 0;
    return [
      const NoticeCard(
        icon: LucideIcons.messageSquareLock,
        title: 'Pickup code',
        detail: 'SMS sent to the sender. Ask for the code.',
        color: AppTheme.success,
        background: AppTheme.successContainer,
      ),
      const SizedBox(height: 16),
      TextField(
        controller: _code,
        enabled: idle && !blocked,
        keyboardType: TextInputType.number,
        // The code belongs to the sender: nothing is suggested or learned.
        autocorrect: false,
        enableSuggestions: false,
        maxLength: 6,
        inputFormatters: [FilteringTextInputFormatter.digitsOnly],
        textAlign: TextAlign.center,
        style: Theme.of(context).textTheme.headlineSmall
            ?.copyWith(letterSpacing: 8),
        decoration: const InputDecoration(
          labelText: 'Enter the 6-digit code',
          border: OutlineInputBorder(),
        ),
      ),
      DetailRow(
        'Time left',
        expired ? 'Expired' : countdownLabel(code.expiresAt.difference(now)),
      ),
      DetailRow('Attempts left', '${code?.attemptsLeft ?? 0}'),
      const SizedBox(height: 4),
      Align(
        alignment: Alignment.centerLeft,
        child: TextButton(
          onPressed: idle && canResend && resendIn <= Duration.zero
              ? _resend
              : null,
          child: Text(
            command == PickupCommand.resend
                ? 'Sending another code...'
                : !canResend
                ? 'No other code can be sent'
                : resendIn > Duration.zero
                ? 'Resend code in ${countdownLabel(resendIn)}'
                : 'Resend code (${code.resendsLeft} left)',
          ),
        ),
      ),
      const SizedBox(height: 12),
      const _Hint('Confirm pickup only with the parcel in hand.'),
      ValueListenableBuilder(
        valueListenable: _code,
        builder: (context, value, _) => FilledButton(
          onPressed: idle && !blocked && value.text.length == 6
              ? _confirm
              : null,
          child: Text(
            command == PickupCommand.confirm
                ? 'Confirming pickup...'
                : 'Confirm pickup',
          ),
        ),
      ),
    ];
  }

  List<Widget> _collected(Pickup pickup) {
    final route = widget.route.route;
    final updated = _routeStop?.status == StopStatus.completed;
    final next = updated ? route?.nextStop : null;
    return [
      NoticeCard(
        icon: LucideIcons.packageCheck,
        title: 'Collected ${momentLabel(pickup.collectedAt!)}',
        detail: 'The parcel is on board. The delivery is in transit.',
        color: AppTheme.success,
        background: AppTheme.successContainer,
      ),
      const SizedBox(height: 12),
      if (updated)
        _Panel(
          title: 'Route progress',
          children: [
            const SizedBox(height: 8),
            Text(progressLabel(route!)),
            Text(loadLabel(route.load)),
            if (next != null)
              DetailRow(
                'Next stop',
                '${stopLabel(next.type)} · ${addressLabel(next.address)}',
              ),
          ],
        )
      else
        const _Hint('Updating your route...'),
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

class _Hint extends StatelessWidget {
  const _Hint(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 12),
    child: Semantics(
      liveRegion: true,
      child: Text(text, textAlign: TextAlign.center),
    ),
  );
}

class _Panel extends StatelessWidget {
  const _Panel({required this.title, required this.children});

  final String title;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    return Card.outlined(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              title,
              style: Theme.of(context).textTheme.titleMedium
                  ?.copyWith(fontWeight: FontWeight.w700),
            ),
            ...children,
          ],
        ),
      ),
    );
  }
}

class _DetailsCard extends StatelessWidget {
  const _DetailsCard({
    required this.stop,
    required this.pickup,
    required this.status,
    required this.onCall,
  });

  final RouteStop stop;
  final Pickup pickup;
  final DeliveryStatus status;
  final VoidCallback onCall;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final parcel = pickup.parcel;
    final contact = pickup.contact;
    final instructions = pickup.instructions?.trim() ?? '';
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
                  'Pickup',
                  style: theme.textTheme.titleMedium?.copyWith(
                    fontWeight: FontWeight.w700,
                  ),
                ),
                StatusChip(
                  status.label,
                  color: colors.onPrimaryContainer,
                  background: colors.primaryContainer,
                ),
              ],
            ),
            DetailRow('Address', addressLabel(stop.address)),
            DetailRow('Time window', windowLabel(stop.timeWindow)),
            if (contact != null) ...[
              DetailRow('Sender', contact.fullName),
              const SizedBox(height: 12),
              OutlinedButton.icon(
                onPressed: onCall,
                icon: const Icon(LucideIcons.phone, size: 20),
                label: const Text('Call sender'),
              ),
            ],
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
            Text(dimensionsLabel(parcel)),
            const SizedBox(height: 8),
            Text(
              instructions.isEmpty ? 'No special instructions' : instructions,
            ),
          ],
        ),
      ),
    );
  }
}
