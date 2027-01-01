import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:url_launcher/url_launcher.dart';

import '../../../../core/widgets/phone_call.dart';
import '../../domain/delivery.dart';

/// CLI-05. Contacting the driver is allowed from Scheduled, never in Pending.
class AssignedDriverCard extends StatelessWidget {
  const AssignedDriverCard({
    super.key,
    required this.delivery,
    this.open = launchUrl,
  });

  final Delivery delivery;
  final Future<bool> Function(Uri uri) open;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final assigned = delivery.status.hasDriver;
    final driver = assigned ? delivery.driver : null;
    final secondary = theme.textTheme.bodySmall?.copyWith(
      color: colors.onSurfaceVariant,
    );
    final name =
        driver?.name ?? (assigned ? 'Driver assigned' : 'Not assigned yet');
    return Card.outlined(
      margin: EdgeInsets.zero,
      color: colors.surface,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: 8,
          children: [
            Text('Assigned driver', style: theme.textTheme.titleSmall),
            Row(
              children: [
                CircleAvatar(
                  backgroundColor: colors.primaryContainer,
                  foregroundColor: colors.onPrimaryContainer,
                  child: const Icon(LucideIcons.userRound, size: 20),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    spacing: 2,
                    children: [
                      Text(
                        name,
                        style: theme.textTheme.titleSmall?.copyWith(
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      if (driver != null) ...[
                        Text('Delivery driver', style: secondary),
                        Text(driver.vehicle, style: secondary),
                        SelectableText(driver.phoneNumber, style: secondary),
                      ] else
                        Text(
                          assigned
                              ? 'Contact details are not available yet.'
                              : 'We are arranging your delivery.',
                          style: secondary,
                        ),
                    ],
                  ),
                ),
                if (driver != null && delivery.canContactDriver)
                  IconButton.outlined(
                    tooltip: 'Contact driver',
                    onPressed: () =>
                        callNumber(context, driver.phoneNumber, open),
                    icon: Icon(LucideIcons.phone, color: colors.primary),
                  ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
