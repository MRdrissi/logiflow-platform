import 'package:flutter/material.dart';

import '../../domain/delivery.dart';
import 'cancel_delivery_screen.dart' show cancellationReasonLabel;

enum CancellationSuccessAction { viewDelivery, myDeliveries }

/// CLI-07-C displays the verified server response. It has no write access.
class CancellationSuccessScreen extends StatelessWidget {
  const CancellationSuccessScreen({super.key, required this.delivery});

  final Delivery delivery;

  void _close(BuildContext context, CancellationSuccessAction action) {
    if (ModalRoute.of(context)?.isCurrent != true) return;
    Navigator.of(context).pop(action);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final text = theme.textTheme;
    return Scaffold(
      appBar: AppBar(title: const Text('Cancellation confirmed')),
      body: SafeArea(
        child: Align(
          alignment: Alignment.topCenter,
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 560),
            child: LayoutBuilder(
              builder: (context, bounds) => SingleChildScrollView(
                child: ConstrainedBox(
                  constraints: BoxConstraints(minHeight: bounds.maxHeight),
                  child: Padding(
                    padding: const EdgeInsets.fromLTRB(24, 32, 24, 20),
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            const Center(
                              child: CircleAvatar(
                                radius: 34,
                                backgroundColor: Color(0xFFDCFCE7),
                                child: Icon(
                                  Icons.check_rounded,
                                  color: Color(0xFF15803D),
                                  size: 44,
                                ),
                              ),
                            ),
                            const SizedBox(height: 20),
                            Semantics(
                              header: true,
                              child: Text(
                                'Delivery cancelled',
                                textAlign: TextAlign.center,
                                style: text.titleLarge?.copyWith(
                                  fontWeight: FontWeight.w700,
                                  color: colors.primary,
                                ),
                              ),
                            ),
                            const SizedBox(height: 8),
                            Text(
                              'Your delivery has been cancelled successfully.',
                              textAlign: TextAlign.center,
                              style: text.bodyMedium?.copyWith(
                                color: colors.onSurfaceVariant,
                              ),
                            ),
                            const SizedBox(height: 28),
                            _CancellationSummary(delivery: delivery),
                            const SizedBox(height: 32),
                          ],
                        ),
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          spacing: 8,
                          children: [
                            FilledButton(
                              onPressed: () => _close(
                                context,
                                CancellationSuccessAction.viewDelivery,
                              ),
                              child: const Text('View delivery'),
                            ),
                            OutlinedButton(
                              onPressed: () => _close(
                                context,
                                CancellationSuccessAction.myDeliveries,
                              ),
                              style: OutlinedButton.styleFrom(
                                minimumSize: const Size(0, 48),
                              ),
                              child: const Text('My deliveries'),
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _CancellationSummary extends StatelessWidget {
  const _CancellationSummary({required this.delivery});

  final Delivery delivery;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final label = theme.textTheme.bodySmall?.copyWith(
      color: colors.onSurfaceVariant,
    );
    final reason = delivery.cancellation?.reason;
    final reference = delivery.reference.trim();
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
              runSpacing: 6,
              children: [
                Text('Delivery reference', style: label),
                DecoratedBox(
                  decoration: ShapeDecoration(
                    color: colors.errorContainer,
                    shape: const StadiumBorder(),
                  ),
                  child: Padding(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 12,
                      vertical: 4,
                    ),
                    child: Text(
                      'Cancelled',
                      style: theme.textTheme.labelMedium?.copyWith(
                        color: colors.onErrorContainer,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 6),
            Text(
              reference.isEmpty ? 'Unavailable' : reference,
              style: theme.textTheme.titleMedium?.copyWith(
                color: colors.primary,
                fontWeight: FontWeight.w700,
              ),
            ),
            const Divider(height: 28),
            Text('Cancellation reason', style: label),
            const SizedBox(height: 6),
            Text(
              reason == null ? 'Unavailable' : cancellationReasonLabel(reason),
              style: theme.textTheme.titleSmall?.copyWith(
                fontWeight: FontWeight.w600,
              ),
            ),
          ],
        ),
      ),
    );
  }
}
