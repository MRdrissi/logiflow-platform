import 'package:flutter/material.dart';

import '../../domain/delivery_requests.dart';

// Temporary read-only handoff until CLI-03 (SDA-114).
Future<int?> previewQuote(BuildContext context, DeliveryQuote quote) {
  final cents = quote.price.centimes;

  final amount = '${cents ~/ 100}.${(cents % 100).toString().padLeft(2, '0')}';

  return showDialog<int>(
    context: context,
    builder: (ctx) => SimpleDialog(
      title: const Text('Delivery quote'),
      children: [
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 12),
          child: Text(
            '$amount MAD · ${quote.distanceKm} km · '
            '${quote.estimatedDurationMinutes} min\n'
            'No delivery has been created.',
          ),
        ),

        for (final (i, label) in [
          'Edit pickup',
          'Edit drop-off',
          'Edit package',
        ].indexed)
          SimpleDialogOption(
            onPressed: () => Navigator.pop(ctx, i),
            child: Text(label),
          ),
      ],
    ),
  );
}
