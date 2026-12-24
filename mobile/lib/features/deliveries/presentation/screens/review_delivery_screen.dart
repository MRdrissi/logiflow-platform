import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:mobile/features/deliveries/data/delivery_repository.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';
import 'package:mobile/features/deliveries/presentation/delivery_confirmation.dart';
import 'package:mobile/features/deliveries/presentation/widgets/delivery_review_cards.dart';

sealed class DeliveryReviewResult {
  const DeliveryReviewResult();
}

class EditDelivery extends DeliveryReviewResult {
  final ReviewSection section;
  const EditDelivery(this.section);
}

class DeliveryCreated extends DeliveryReviewResult {
  final Delivery delivery;
  const DeliveryCreated(this.delivery);
}

/// Push this route once per reviewed quote. Its caller owns the form.
class ReviewDeliveryScreen extends StatefulWidget {
  final DeliveryRepository deliveries;
  final DeliveryQuote quote;

  const ReviewDeliveryScreen({
    super.key,
    required this.deliveries,
    required this.quote,
  });

  static Future<DeliveryReviewResult?> open(
    BuildContext context, {
    required DeliveryRepository deliveries,
    required DeliveryQuote quote,
  }) => Navigator.of(context).push<DeliveryReviewResult>(
    MaterialPageRoute<DeliveryReviewResult>(
      builder: (_) =>
          ReviewDeliveryScreen(deliveries: deliveries, quote: quote),
    ),
  );

  @override
  State<ReviewDeliveryScreen> createState() => _ReviewDeliveryScreenState();
}

class _ReviewDeliveryScreenState extends State<ReviewDeliveryScreen> {
  late DeliveryConfirmation model = DeliveryConfirmation(
    widget.deliveries,
    widget.quote,
  );
  final scroll = ScrollController();
  bool refreshing = false;
  bool leaving = false;
  bool updated = false;
  DeliveryException? refreshError;

  bool get locked =>
      refreshing || model.busy || model.created != null || leaving;

  @override
  void dispose() {
    scroll.dispose();
    model.dispose();
    super.dispose();
  }

  Future<void> edit(ReviewSection section) async {
    if (locked) return;
    leaving = true;
    // A lost response is not proof that creation failed.
    if (model.error != null && model.canConfirm) {
      final leave = await showDialog<bool>(
        context: context,
        builder: (ctx) => AlertDialog(
          title: const Text('Leave this review?'),
          content: const Text(
            'Your delivery may already exist. Retry here with the same request '
            'or check My deliveries before starting another one.',
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(ctx, true),
              child: const Text('Leave review'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(ctx, false),
              child: const Text('Stay'),
            ),
          ],
        ),
      );
      if (!mounted) return;
      if (leave != true) {
        setState(() => leaving = false);
        return;
      }
    }
    if (mounted) Navigator.pop(context, EditDelivery(section));
  }

  Future<void> confirm() async {
    if (locked || !model.canConfirm) return;
    final delivery = await model.confirm();
    if (!mounted || delivery == null) return;
    Navigator.pop(context, DeliveryCreated(delivery));
  }

  Future<void> refreshQuote() async {
    if (locked || !model.needsNewQuote) return;
    setState(() {
      refreshing = true;
      refreshError = null;
    });
    try {
      final quote = await widget.deliveries.quote(model.quote.draft);
      if (!mounted) return;
      final previous = model;
      setState(() {
        model = DeliveryConfirmation(widget.deliveries, quote);
        updated = true;
      });
      previous.dispose();
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted && scroll.hasClients) {
          scroll.jumpTo(scroll.position.maxScrollExtent);
        }
      });
    } on DeliveryException catch (error) {
      if (mounted) setState(() => refreshError = error);
    } finally {
      if (mounted) setState(() => refreshing = false);
    }
  }

  String message(DeliveryException error) => switch (error.failure) {
    DeliveryFailure.requote =>
      'This quote is no longer valid. Get a new price before confirming.',
    DeliveryFailure.unauthorized => 'Your session expired. Sign in again.',
    DeliveryFailure.forbidden => 'This account cannot confirm the delivery.',
    DeliveryFailure.addressNotResolved =>
      'Edit the address and choose a point closer to a road.',
    DeliveryFailure.notFeasible =>
      'Check the route, time windows and package limits.',
    DeliveryFailure.validation =>
      error.code == 'INVALID_TIME_WINDOW'
          ? 'Edit pickup or drop-off to select a valid time.'
          : 'Check the addresses, times and package details.',
    DeliveryFailure.idempotencyConflict =>
      'This request conflicts with an earlier one. Check My deliveries.',
    DeliveryFailure.network ||
    DeliveryFailure.invalidResponse ||
    DeliveryFailure.unavailable =>
      model.needsNewQuote
          ? 'Could not update the price. Try again.'
          : 'Confirmation could not be verified. Retry with the same request.',
    _ => 'Unable to confirm. Check My deliveries before trying again.',
  };

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: model,
    builder: (context, _) {
      final theme = Theme.of(context);
      final error = refreshError ?? model.error;
      final renew = model.needsNewQuote;
      final busy = refreshing || model.busy;
      final String? notice = busy
          ? null
          : error != null
          ? message(error)
          : updated
          ? 'Price updated. Review the new total before confirming.'
          : null;
      final label = renew
          ? 'Get new price'
          : error != null && model.canConfirm
          ? 'Retry confirmation'
          : 'Confirm delivery';
      final VoidCallback? back = locked
          ? null
          : () => edit(ReviewSection.package);
      return PopScope<DeliveryReviewResult>(
        canPop: false,
        onPopInvokedWithResult: (didPop, _) {
          if (!didPop) back?.call();
        },
        child: Scaffold(
          appBar: AppBar(
            automaticallyImplyLeading: false,
            title: const Text('New delivery'),
            actions: [
              IconButton(
                tooltip: 'Close review',
                onPressed: back,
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
                    Expanded(
                      child: SingleChildScrollView(
                        controller: scroll,
                        padding: const EdgeInsets.all(16),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            const _CompletedSteps(),
                            const SizedBox(height: 20),
                            Text(
                              'Review & confirmation',
                              style: theme.textTheme.headlineSmall?.copyWith(
                                fontWeight: FontWeight.bold,
                              ),
                            ),
                            const SizedBox(height: 16),
                            DeliveryReviewCards(
                              quote: model.quote,
                              onEdit: locked ? null : edit,
                            ),
                          ],
                        ),
                      ),
                    ),
                    const Divider(height: 1),
                    Padding(
                      padding: const EdgeInsets.all(12),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          if (notice != null)
                            Semantics(
                              liveRegion: true,
                              child: Padding(
                                padding: const EdgeInsets.only(bottom: 12),
                                child: Text(
                                  notice,
                                  style: theme.textTheme.bodyMedium?.copyWith(
                                    color: error != null
                                        ? theme.colorScheme.error
                                        : theme.colorScheme.primary,
                                  ),
                                ),
                              ),
                            ),
                          OverflowBar(
                            spacing: 12,
                            overflowSpacing: 8,
                            alignment: MainAxisAlignment.spaceBetween,
                            overflowAlignment: OverflowBarAlignment.end,
                            children: [
                              OutlinedButton(
                                onPressed: back,
                                child: const Text('Back'),
                              ),
                              FilledButton(
                                key: const ValueKey('review-action'),
                                onPressed: locked
                                    ? null
                                    : renew
                                    ? refreshQuote
                                    : model.canConfirm
                                    ? confirm
                                    : null,
                                child: busy
                                    ? SizedBox.square(
                                        dimension: 22,
                                        child: CircularProgressIndicator(
                                          strokeWidth: 2,
                                          semanticsLabel: refreshing
                                              ? 'Updating price'
                                              : 'Confirming delivery',
                                        ),
                                      )
                                    : Text(label),
                              ),
                            ],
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
    },
  );
}

class _CompletedSteps extends StatelessWidget {
  const _CompletedSteps();

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        for (final label in ['Pickup', 'Drop-off', 'Package'])
          Expanded(
            child: Column(
              children: [
                Icon(LucideIcons.circleCheck, color: theme.colorScheme.primary),
                const SizedBox(height: 4),
                Text(
                  label,
                  style: theme.textTheme.labelMedium,
                  textAlign: TextAlign.center,
                ),
              ],
            ),
          ),
      ],
    );
  }
}
