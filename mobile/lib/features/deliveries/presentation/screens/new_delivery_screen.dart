import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../data/delivery_repository.dart';
import '../../domain/delivery.dart';
import '../../domain/delivery_draft.dart';
import '../delivery_form.dart';
import '../widgets/delivery_fields.dart';
import 'location_screen.dart';
import 'review_delivery_screen.dart';

class NewDeliveryScreen extends StatefulWidget {
  final DeliveryRepository deliveries;
  final PickPin choosePin;
  final PickTime chooseTime;

  const NewDeliveryScreen({
    super.key,
    required this.deliveries,
    this.choosePin = pickLocation,
    this.chooseTime = pickSchedule,
  });

  @override
  State<NewDeliveryScreen> createState() => _NewDeliveryScreenState();
}

class _NewDeliveryScreenState extends State<NewDeliveryScreen> {
  final pickup = StopInput();
  final dropoff = StopInput();
  final parcel = ParcelInput();
  final forms = List.generate(3, (_) => GlobalKey<FormState>());
  final scroll = ScrollController();
  int step = 0;
  bool busy = false;
  bool closing = false;
  String? error;

  @override
  void dispose() {
    scroll.dispose();
    super.dispose();
  }

  void go(int index, {String? message}) {
    FocusScope.of(context).unfocus();
    setState(() {
      step = index;
      error = message;
    });
    if (scroll.hasClients) scroll.jumpTo(0);
  }

  Future<void> close() async {
    if (busy || closing) return;
    closing = true;
    final leave = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Discard this delivery?'),
        content: const Text(
          'Your entries will be lost. No delivery has been created.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Keep editing'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('Discard'),
          ),
        ],
      ),
    );
    closing = false;
    if (mounted && leave == true) Navigator.pop(context);
  }

  Future<void> next() async {
    if (busy || closing) return;
    final form = forms[step].currentState;
    if (form == null || !form.validate()) return;
    if (step < 2) {
      go(step + 1);
      return;
    }
    if (pickupInPast(pickup.center!, DateTime.now())) {
      go(0, message: 'Pickup starts in the past. Select a later time.');
      return;
    }
    final draft = DeliveryDraft(
      pickup: pickup.toPoint(),
      destination: dropoff.toPoint(),
      parcel: parcel.toParcel(),
    );
    FocusScope.of(context).unfocus();
    setState(() {
      busy = true;
      error = null;
    });
    try {
      final quote = await widget.deliveries.quote(draft);
      if (!mounted) return;
      final result = await ReviewDeliveryScreen.open(
        context,
        deliveries: widget.deliveries,
        quote: quote,
      );
      if (!mounted) return;
      switch (result) {
        case DeliveryCreated(:final delivery):
          closing = true;
          Navigator.of(context).pop<Delivery>(delivery);
        case EditDelivery(:final section):
          go(section.index);
        case null:
          go(2);
      }
    } on DeliveryException catch (e) {
      if (!mounted) return;
      final message = switch (e.failure) {
        DeliveryFailure.notFeasible =>
          'Check the route, time windows and package limits.',
        DeliveryFailure.addressNotResolved =>
          'Choose a point closer to a road on the map.',
        DeliveryFailure.unauthorized =>
          'Your session has expired. Sign in again.',
        DeliveryFailure.forbidden => 'This account cannot request a quote.',
        DeliveryFailure.network =>
          'Connection failed. Check your network and retry.',
        DeliveryFailure.validation => switch (e.code) {
          'INVALID_TIME_WINDOW' => 'Check pickup and drop-off times.',
          'INVALID_PARCEL_DIMENSIONS' => 'Check all three package dimensions.',
          _ => 'Check both addresses, times and package details.',
        },
        _ => 'Price unavailable. Your entries are saved on this screen. Try again.',
      };
      go(step, message: message);
    } finally {
      if (mounted && !closing) setState(() => busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    const labels = ['Pickup', 'Drop-off', 'Package'];
    final theme = Theme.of(context);
    return PopScope<Delivery>(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop || busy || closing) return;
        if (step > 0) {
          go(step - 1);
        } else {
          close();
        }
      },
      child: Scaffold(
        appBar: AppBar(
          automaticallyImplyLeading: false,
          title: const Text('New delivery'),
          actions: [
            IconButton(
              tooltip: 'Close',
              onPressed: busy ? null : close,
              icon: const Icon(LucideIcons.x),
            ),
          ],
        ),
        body: SafeArea(
          child: Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 620),
              child: Column(
                children: [
                  Padding(
                    padding: const EdgeInsets.all(16),
                    child: Row(
                      children: [
                        for (var i = 0; i < 3; i++)
                          Expanded(
                            child: Column(
                              children: [
                                CircleAvatar(
                                  radius: 15,
                                  backgroundColor: i <= step
                                      ? theme.colorScheme.primary
                                      : theme
                                            .colorScheme
                                            .surfaceContainerHighest,
                                  foregroundColor: i <= step
                                      ? theme.colorScheme.onPrimary
                                      : theme.colorScheme.onSurface,
                                  child: i < step
                                      ? const Icon(LucideIcons.check, size: 16)
                                      : Text('${i + 1}'),
                                ),
                                const SizedBox(height: 4),
                                Text(
                                  labels[i],
                                  style: theme.textTheme.labelMedium,
                                ),
                              ],
                            ),
                          ),
                      ],
                    ),
                  ),
                  Expanded(
                    child: SingleChildScrollView(
                      controller: scroll,
                      padding: const EdgeInsets.symmetric(
                        horizontal: 20,
                        vertical: 8,
                      ),
                      child: AbsorbPointer(
                        absorbing: busy,
                        child: Form(
                          key: forms[step],
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.stretch,
                            children: [
                              Text(
                                '${labels[step]} information',
                                style: theme.textTheme.titleLarge,
                              ),
                              if (error != null)
                                Semantics(
                                  liveRegion: true,
                                  child: Padding(
                                    padding: const EdgeInsets.only(top: 12),
                                    child: Text(
                                      error!,
                                      style: TextStyle(
                                        color: theme.colorScheme.error,
                                      ),
                                    ),
                                  ),
                                ),
                              const SizedBox(height: 20),
                              if (step < 2)
                                StopFields(
                                  stop: step == 0 ? pickup : dropoff,
                                  pickup: step == 0,
                                  choosePin: widget.choosePin,
                                  chooseTime: widget.chooseTime,
                                )
                              else
                                ParcelFields(input: parcel),
                            ],
                          ),
                        ),
                      ),
                    ),
                  ),
                  Padding(
                    padding: const EdgeInsets.all(16),
                    child: Row(
                      children: [
                        if (step > 0) ...[
                          OutlinedButton(
                            onPressed: busy ? null : () => go(step - 1),
                            child: const Text('Back'),
                          ),
                          const SizedBox(width: 12),
                        ],
                        Expanded(
                          child: FilledButton(
                            onPressed: busy ? null : next,
                            child: busy
                                ? const SizedBox.square(
                                    dimension: 22,
                                    child: CircularProgressIndicator(
                                      strokeWidth: 2,
                                    ),
                                  )
                                : Text(
                                    step == 2 ? 'Calculate price' : 'Continue',
                                  ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
