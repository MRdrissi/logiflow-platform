import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:mobile/features/deliveries/domain/delivery_draft.dart';
import 'package:mobile/features/deliveries/domain/delivery_requests.dart';

/// The order matches the three steps of NewDeliveryScreen.
enum ReviewSection { pickup, dropoff, package }

class DeliveryReviewCards extends StatelessWidget {
  final DeliveryQuote quote;

  /// Pass null while confirming to prevent changes to the reviewed draft.
  final ValueChanged<ReviewSection>? onEdit;

  const DeliveryReviewCards({
    super.key,
    required this.quote,
    required this.onEdit,
  });

  @override
  Widget build(BuildContext context) {
    final draft = quote.draft;
    final parcel = draft.parcel;
    final category = parcel.category.name;
    final dimensions = [
      parcel.lengthCm,
      parcel.widthCm,
      parcel.heightCm,
    ].map(_number).join(' × ');

    VoidCallback? edit(ReviewSection section) {
      final callback = onEdit;
      return callback == null ? null : () => callback(section);
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 12,
      children: [
        _stop(context, draft.pickup, true, edit(ReviewSection.pickup)),
        _stop(context, draft.destination, false, edit(ReviewSection.dropoff)),
        _ReviewCard(
          icon: LucideIcons.package,
          label: 'Package',
          onEdit: edit(ReviewSection.package),
          title:
          '${category[0].toUpperCase()}${category.substring(1)} · '
              '${_number(parcel.weightKg)} kg',
          summary:
          '$dimensions cm · ${parcel.fragile ? "Fragile" : "Not fragile"}',
          details: [Text(parcel.description)],
        ),
        _PriceCard(quote),
      ],
    );
  }

  Widget _stop(
      BuildContext context,
      DeliveryPoint point,
      bool pickup,
      VoidCallback? onEdit,
      ) {
    final local = MaterialLocalizations.of(context);
    final start = point.timeWindow.startAt.toLocal();
    final end = point.timeWindow.endAt.toLocal();
    final center = start.add(const Duration(minutes: 15));
    String time(DateTime value) => local.formatTimeOfDay(
      TimeOfDay.fromDateTime(value),
      alwaysUse24HourFormat: true,
    );
    String date(DateTime value) => local.formatShortDate(value);
    final range = DateUtils.isSameDay(start, end)
        ? '${time(start)} – ${time(end)}'
        : '${date(start)} ${time(start)} – ${date(end)} ${time(end)}';
    final address = point.address;
    final instructions = point.instructions?.trim() ?? '';
    final postalCode = address.postalCode?.trim() ?? '';

    return _ReviewCard(
      label: pickup ? 'Pickup' : 'Drop-off',
      icon: pickup ? LucideIcons.locateFixed : LucideIcons.mapPin,
      initiallyExpanded: pickup,
      onEdit: onEdit,
      title: '${address.street}, ${address.city}',
      summary: '${date(center)} · ${time(center)} ± 15 min',
      details: [
        Text(
          [
            if (postalCode.isNotEmpty) postalCode,
            address.countryCode,
          ].join(' · '),
        ),
        Text(point.contact.fullName),
        Text(point.contact.phoneNumber),
        Text('Time window: $range'),
        Text('Instructions: ${instructions.isEmpty ? "None" : instructions}'),
      ],
    );
  }
}

String _number(double value) =>
    value.toString().replaceFirst(RegExp(r'\.0$'), '');

class _ReviewCard extends StatefulWidget {
  final IconData icon;
  final String label;
  final String title;
  final String summary;
  final List<Widget> details;
  final VoidCallback? onEdit;
  final bool initiallyExpanded;

  const _ReviewCard({
    required this.icon,
    required this.label,
    required this.title,
    required this.summary,
    required this.details,
    required this.onEdit,
    this.initiallyExpanded = false,
  });

  @override
  State<_ReviewCard> createState() => _ReviewCardState();
}

class _ReviewCardState extends State<_ReviewCard> {
  late bool expanded = widget.initiallyExpanded;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final section = widget.label.toLowerCase();

    return Card.outlined(
      margin: EdgeInsets.zero,
      color: colors.surface,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              const SizedBox(width: 12),
              Icon(widget.icon, size: 19, color: colors.primary),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  '${widget.label} information',
                  style: theme.textTheme.titleSmall?.copyWith(
                    fontWeight: FontWeight.bold,
                  ),
                ),
              ),
              TextButton(
                key: ValueKey('edit-$section'),
                onPressed: widget.onEdit,
                child: Text('Edit', semanticsLabel: 'Edit $section'),
              ),
              IconButton(
                tooltip: '${expanded ? "Collapse" : "Expand"} $section',
                onPressed: () => setState(() => expanded = !expanded),
                icon: Icon(
                  expanded ? LucideIcons.chevronDown : LucideIcons.chevronRight,
                  size: 18,
                ),
              ),
            ],
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 0, 16, 14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              spacing: 4,
              children: [
                if (expanded) const Divider(height: 8),
                Text(widget.title, style: theme.textTheme.titleSmall),
                Text(
                  widget.summary,
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: colors.onSurfaceVariant,
                  ),
                ),
                if (expanded) ...widget.details,
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _PriceCard extends StatelessWidget {
  final DeliveryQuote quote;
  const _PriceCard(this.quote);

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final cents = quote.price.centimes;
    final price =
        '${cents ~/ 100}.${(cents % 100).toString().padLeft(2, '0')} MAD';

    return Card.filled(
      margin: EdgeInsets.zero,
      color: colors.primaryContainer,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              children: [
                Icon(
                  LucideIcons.receiptText,
                  size: 19,
                  color: colors.onPrimaryContainer,
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    'Delivery price',
                    style: theme.textTheme.titleSmall?.copyWith(
                      color: colors.onPrimaryContainer,
                    ),
                  ),
                ),
              ],
            ),
            const Divider(),
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: 12,
              children: [
                Text(
                  'Total',
                  style: theme.textTheme.titleSmall?.copyWith(
                    color: colors.onPrimaryContainer,
                  ),
                ),
                Text(
                  price,
                  style: theme.textTheme.headlineSmall?.copyWith(
                    color: colors.onPrimaryContainer,
                    fontWeight: FontWeight.bold,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 4),
            Text(
              '${_number(quote.distanceKm)} km · ${quote.estimatedDurationMinutes} min',
              style: theme.textTheme.bodyMedium?.copyWith(
                color: colors.onPrimaryContainer,
              ),
            ),
          ],
        ),
      ),
    );
  }
}
