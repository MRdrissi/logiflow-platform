import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';

/// Read-only snapshot returned by the creation endpoint.
class DeliveryDetailScreen extends StatelessWidget {
  final Delivery delivery;

  const DeliveryDetailScreen({super.key, required this.delivery});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final parcel = delivery.parcel;
    final cents = delivery.price?.centimes;
    final status = switch (delivery.status) {
      DeliveryStatus.requested => 'Pending',
      DeliveryStatus.cancelled => 'Cancelled',
    };

    return Scaffold(
      appBar: AppBar(title: const Text('Delivery details')),
      body: SafeArea(
        child: Align(
          alignment: Alignment.topCenter,
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 620),
            child: ListView(
              padding: const EdgeInsets.all(16),
              children: [
                Text('Delivery reference', style: theme.textTheme.labelLarge),
                SelectableText(
                  delivery.reference,
                  style: theme.textTheme.titleLarge,
                ),
                const SizedBox(height: 8),
                Text(
                  status,
                  style: theme.textTheme.titleMedium?.copyWith(
                    color: theme.colorScheme.primary,
                    fontWeight: FontWeight.bold,
                  ),
                ),
                const SizedBox(height: 12),
                _stop(
                  context,
                  'Pickup',
                  LucideIcons.locateFixed,
                  delivery.pickup,
                ),
                _stop(
                  context,
                  'Drop-off',
                  LucideIcons.mapPin,
                  delivery.destination,
                ),
                if (parcel != null)
                  _card(context, 'Package', LucideIcons.package, [
                    parcel.description,
                    '${parcel.weightKg} kg · ${parcel.lengthCm} × ${parcel.widthCm} × ${parcel.heightCm} cm',
                    if (parcel.fragile) 'Fragile',
                  ]),
                if (cents != null)
                  _card(context, 'Delivery price', LucideIcons.receiptText, [
                    '${cents ~/ 100}.${(cents % 100).toString().padLeft(2, '0')} MAD',
                  ]),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _stop(
    BuildContext context,
    String label,
    IconData icon,
    RecordedPoint? point,
  ) {
    final local = MaterialLocalizations.of(context);
    final address = point?.address;
    final contact = point?.contact;
    final window = point?.timeWindow;
    final instructions = point?.instructions?.trim() ?? '';
    String when(DateTime instant) {
      final value = instant.toLocal();
      final time = local.formatTimeOfDay(
        TimeOfDay.fromDateTime(value),
        alwaysUse24HourFormat: true,
      );
      return '${local.formatShortDate(value)} $time';
    }

    return _card(context, label, icon, [
      if (address != null) '${address.street}, ${address.city}',
      if (contact != null) '${contact.fullName} · ${contact.phoneNumber}',
      if (window != null) '${when(window.startAt)} – ${when(window.endAt)}',
      if (instructions.isNotEmpty) instructions,
    ]);
  }

  Widget _card(
    BuildContext context,
    String title,
    IconData icon,
    List<String> lines,
  ) {
    final theme = Theme.of(context);
    return Card.outlined(
      margin: const EdgeInsets.only(bottom: 12),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: 6,
          children: [
            Row(
              children: [
                Icon(icon, color: theme.colorScheme.primary, size: 20),
                const SizedBox(width: 10),
                Expanded(
                  child: Text(title, style: theme.textTheme.titleMedium),
                ),
              ],
            ),
            if (lines.isEmpty) const Text('Not available'),
            for (final line in lines) Text(line),
          ],
        ),
      ),
    );
  }
}
