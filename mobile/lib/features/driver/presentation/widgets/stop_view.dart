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
import '../../domain/stop_details.dart';
import '../driver_labels.dart';
import '../route_controller.dart';
import '../stop_controller.dart';
import 'detail_row.dart';
import 'failure_card.dart';
import 'incident_link.dart';
import 'notice_card.dart';
import 'status_chip.dart';
import 'view_stop_button.dart';

/// What DRV-04 and DRV-05 share: departure, arrival, code and route progress.
abstract class StopView extends StatefulWidget {
  const StopView({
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

  /// The driver no longer has this stop: cancelled, reassigned or closed.
  final ValueChanged<Mission> onClosed;
  final VoidCallback onViewRoute;
  final Future<void> Function(RouteStop stop) onViewStop;
  final Future<bool> Function(Uri uri) open;
}

abstract class StopViewState<V extends StopView, D extends StopDetails>
    extends State<V> {
  StopController<D> get controller;

  /// `Pickup` or `Drop-off`.
  String get name => stopLabel(widget.stop.type);

  /// The person met there.
  String get person;
  String get title;

  /// The time left of the code is on screen.
  bool get showsCode;
  List<Widget> content(Mission mission, D details);

  late final Timer _timer;
  late final AppLifecycleListener _lifecycle;
  final _code = TextEditingController();
  int _seconds = 0;
  bool _done = false;

  @override
  void initState() {
    super.initState();
    controller.addListener(_onChange);
    unawaited(controller.refresh());
    _timer = Timer.periodic(const Duration(seconds: 1), (_) => _tick());
    _lifecycle = AppLifecycleListener(onResume: () => controller.check());
  }

  void _onChange() {
    if (controller.withdrawn) {
      controller.removeListener(_onChange);
      widget.onClosed(controller.mission!);
    } else if (controller.done && !_done) {
      _done = true;
      // By its reference: after the last stop, it is no longer the current route.
      unawaited(widget.route.open(controller.mission?.routeReference));
    }
  }

  /// The system answers a departure, then updates the route, within seconds.
  void _tick() {
    final state = WidgetsBinding.instance.lifecycleState;
    if (state != null && state != AppLifecycleState.resumed) return;
    _seconds++;
    if (controller.done) {
      if (_seconds.isEven && _routeStop?.status != StopStatus.completed) {
        unawaited(widget.route.check());
      }
      return;
    }
    if (_seconds % (controller.awaitsDeparture ? 2 : 30) == 0) {
      unawaited(controller.check());
    }
    if (showsCode) setState(() {});
  }

  @override
  void dispose() {
    _timer.cancel();
    _lifecycle.dispose();
    controller.dispose();
    _code.dispose();
    super.dispose();
  }

  RouteStop? get _routeStop => widget.route.route?.stops
      .where(
        (stop) =>
            stop.deliveryId == widget.stop.deliveryId &&
            stop.type == widget.stop.type,
      )
      .firstOrNull;

  Future<void> _submitCode() async {
    FocusScope.of(context).unfocus();
    await controller.submitCode(_code.text);
    // After a lost answer, the same code can be sent again.
    if (mounted && controller.failure != DriverFailure.network) _code.clear();
  }

  Future<void> _resend() async {
    await controller.resend();
    if (mounted) _code.clear();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return ListenableBuilder(
      listenable: Listenable.merge([controller, widget.route]),
      builder: (context, _) {
        final mission = controller.mission;
        final details = controller.details;
        final failure = controller.failure;
        return RefreshIndicator(
          onRefresh: controller.refresh,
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
                    canRetry: details == null || failure.isTemporary,
                    onRetry: controller.loading || controller.command != null
                        ? null
                        : controller.refresh,
                  ),
                  const SizedBox(height: 12),
                ],
                if (mission != null && details != null) ...[
                  ...content(mission, details),
                  if (!controller.done) ...[
                    const SizedBox(height: 8),
                    const IncidentLink(),
                  ],
                ] else if (failure == null)
                  LinearProgressIndicator(
                    semanticsLabel: 'Loading the ${name.toLowerCase()}',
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

  /// View A, before and after the departure.
  List<Widget> departureStep(
    Mission mission,
    D details,
    DeliveryStatus status,
  ) {
    final command = controller.command;
    final awaiting = controller.awaitsDeparture;
    final nextAttempt = mission.nextAttemptAt;
    final tooEarly = nextAttempt != null && nextAttempt.isAfter(DateTime.now());
    final place = name.toLowerCase();
    return [
      _DetailsCard(
        name: name,
        person: person,
        stop: widget.stop,
        details: details,
        status: status,
        onCall: () =>
            callNumber(context, details.contact!.phoneNumber, widget.open),
      ),
      const SizedBox(height: 20),
      if (controller.departed) ...[
        StopHint('Your arrival sends a code to the $person by SMS.'),
        FilledButton(
          onPressed: command == null ? controller.arrive : null,
          child: Text(
            command == StopCommand.arrive
                ? 'Recording your arrival...'
                : 'Arrived at $place',
          ),
        ),
      ] else ...[
        if (awaiting)
          const StopHint('Waiting for confirmation. Do not leave yet.')
        else if (tooEarly)
          StopHint('Next attempt from ${clockLabel(nextAttempt)}.'),
        FilledButton(
          onPressed: command == null && !awaiting && !tooEarly
              ? controller.start
              : null,
          child: Text(
            awaiting || command == StopCommand.start
                ? 'Starting $place...'
                : 'Start $place',
          ),
        ),
      ],
    ];
  }

  /// The time left is indicative: only the server refuses a code.
  List<Widget> codeStep(
    D details, {
    required String hint,
    required String label,
    required String busyLabel,
  }) {
    final code = details.code;
    final command = controller.command;
    final idle = command == null;
    final now = DateTime.now();
    final blocked = code == null || code.attemptsLeft == 0;
    final expired = code == null || !code.expiresAt.isAfter(now);
    final resendIn = code == null
        ? Duration.zero
        : code.resendAt.difference(now);
    final canResend = code != null && code.resendsLeft > 0;
    return [
      NoticeCard(
        icon: LucideIcons.messageSquareLock,
        title: '$name code',
        detail: 'SMS sent to the $person. Ask for the code.',
        color: AppTheme.success,
        background: AppTheme.successContainer,
      ),
      const SizedBox(height: 16),
      TextField(
        controller: _code,
        enabled: idle && !blocked,
        keyboardType: TextInputType.number,
        // The code belongs to this person: nothing is suggested or learned.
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
            command == StopCommand.resend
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
      StopHint(hint),
      ValueListenableBuilder(
        valueListenable: _code,
        builder: (context, value, _) => FilledButton(
          onPressed: idle && !blocked && value.text.length == 6
              ? _submitCode
              : null,
          child: Text(command == StopCommand.submitCode ? busyLabel : label),
        ),
      ),
    ];
  }

  /// The new progress and load, once the route has recorded this stop.
  List<Widget> progressStep() {
    final route = widget.route.route;
    final updated = _routeStop?.status == StopStatus.completed;
    final next = updated ? route?.nextStop : null;
    return [
      if (updated)
        StopPanel(
          title: 'Route progress',
          children: [
            const SizedBox(height: 8),
            Text(progressLabel(route!)),
            Text(loadLabel(route.load)),
            if (next != null)
              DetailRow(
                'Next stop',
                '${stopLabel(next.type)} · ${addressLabel(next.address)}',
              )
            else if (route.completedStops == route.totalStops) ...[
              const SizedBox(height: 8),
              const Text('Your route is complete.'),
            ],
          ],
        )
      else
        const StopHint('Updating your route...'),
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

class StopHint extends StatelessWidget {
  const StopHint(this.text, {super.key});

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

class StopPanel extends StatelessWidget {
  const StopPanel({super.key, required this.title, required this.children});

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
    required this.name,
    required this.person,
    required this.stop,
    required this.details,
    required this.status,
    required this.onCall,
  });

  final String name;
  final String person;
  final RouteStop stop;
  final StopDetails details;
  final DeliveryStatus status;
  final VoidCallback onCall;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final parcel = details.parcel;
    final contact = details.contact;
    final instructions = details.instructions?.trim() ?? '';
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
                  name,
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
              DetailRow(
                '${person[0].toUpperCase()}${person.substring(1)}',
                contact.fullName,
              ),
              const SizedBox(height: 12),
              OutlinedButton.icon(
                onPressed: onCall,
                icon: const Icon(LucideIcons.phone, size: 20),
                label: Text('Call $person'),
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
