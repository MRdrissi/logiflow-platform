import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';

enum DeliveryConfirmedAction { viewDelivery, home }

/// Open from the client home after the completed form has been removed.
class DeliveryConfirmedDialog extends StatefulWidget {
  final String reference;

  const DeliveryConfirmedDialog._({required this.reference});

  static Future<DeliveryConfirmedAction> show(
    BuildContext context, {
    required Delivery delivery,
  }) async {
    final action = await showDialog<DeliveryConfirmedAction>(
      context: context,
      barrierDismissible: false,
      builder: (_) => DeliveryConfirmedDialog._(reference: delivery.reference),
    );
    // System Back dismisses the dialog and leaves the client on Home.
    return action ?? DeliveryConfirmedAction.home;
  }

  @override
  State<DeliveryConfirmedDialog> createState() =>
      _DeliveryConfirmedDialogState();
}

class _DeliveryConfirmedDialogState extends State<DeliveryConfirmedDialog> {
  bool _answered = false;

  void _finish(DeliveryConfirmedAction action) {
    if (_answered || ModalRoute.of(context)?.isCurrent != true) return;
    _answered = true;
    Navigator.of(context).pop(action);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final text = theme.textTheme;

    return Dialog(
      insetPadding: const EdgeInsets.symmetric(horizontal: 20, vertical: 24),
      constraints: const BoxConstraints(maxWidth: 380),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(24)),
      backgroundColor: colors.surface,
      child: SingleChildScrollView(
        padding: const EdgeInsets.all(24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const Center(
              child: CircleAvatar(
                radius: 30,
                backgroundColor: Color(0xFFDCFCE7),
                child: Icon(
                  LucideIcons.check,
                  size: 32,
                  color: Color(0xFF15803D),
                ),
              ),
            ),
            const SizedBox(height: 16),
            Semantics(
              header: true,
              liveRegion: true,
              child: Text(
                'Delivery confirmed!',
                textAlign: TextAlign.center,
                style: text.titleLarge?.copyWith(fontWeight: FontWeight.bold),
              ),
            ),
            const SizedBox(height: 8),
            Text(
              'Your delivery request has been created.',
              textAlign: TextAlign.center,
              style: text.bodyMedium?.copyWith(color: colors.onSurfaceVariant),
            ),
            const SizedBox(height: 20),
            DecoratedBox(
              decoration: BoxDecoration(
                color: colors.surfaceContainerLow,
                border: Border.all(color: colors.outlineVariant),
                borderRadius: BorderRadius.circular(12),
              ),
              child: Padding(
                padding: const EdgeInsets.all(12),
                child: Column(
                  children: [
                    Text(
                      'Delivery reference',
                      textAlign: TextAlign.center,
                      style: text.labelMedium?.copyWith(
                        color: colors.onSurfaceVariant,
                      ),
                    ),
                    const SizedBox(height: 4),
                    SelectableText(
                      widget.reference,
                      textAlign: TextAlign.center,
                      style: text.titleMedium?.copyWith(
                        fontWeight: FontWeight.bold,
                        color: colors.primary,
                      ),
                    ),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 20),
            FilledButton(
              onPressed: () => _finish(DeliveryConfirmedAction.viewDelivery),
              child: const Text('View delivery', textAlign: TextAlign.center),
            ),
            const SizedBox(height: 10),
            OutlinedButton(
              onPressed: () => _finish(DeliveryConfirmedAction.home),
              style: OutlinedButton.styleFrom(
                minimumSize: const Size(0, 52),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(12),
                ),
              ),
              child: const Text('Back to home', textAlign: TextAlign.center),
            ),
          ],
        ),
      ),
    );
  }
}
