import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../domain/delivery.dart';
import '../../domain/delivery_draft.dart';
import 'assigned_driver_card.dart';

const _missing = 'Not available';

String _value(String? raw) {
  final value = raw?.trim() ?? '';
  return value.isEmpty ? _missing : value;
}

String _price(MadPrice? price) {
  if (price == null) return _missing;
  final cents = price.centimes;
  final fraction = (cents % 100).toString().padLeft(2, '0');
  return '${cents ~/ 100}.$fraction MAD';
}

String _window(BuildContext context, TimeWindow? window) {
  if (window == null) return _missing;
  final local = MaterialLocalizations.of(context);
  final start = window.startAt.toLocal();
  final end = window.endAt.toLocal();
  String clock(DateTime time) => local.formatTimeOfDay(
    TimeOfDay.fromDateTime(time),
    alwaysUse24HourFormat: true,
  );
  final endDate = DateUtils.isSameDay(start, end)
      ? ''
      : '${local.formatShortDate(end)} · ';
  return '${local.formatShortDate(start)} · ${clock(start)} – $endDate${clock(end)}';
}

String _number(double value) =>
    value.toString().replaceFirst(RegExp(r'\.0$'), '');

String _reason(CancellationReason reason) => switch (reason) {
  CancellationReason.noLongerNeeded => 'No longer needed',
  CancellationReason.incorrectInformation => 'Incorrect information',
  CancellationReason.changeOfPlans => 'Change of plans',
  CancellationReason.timingNoLongerWorks => 'Timing no longer works',
  CancellationReason.other => 'Other',
};

class DeliveryDetailCards extends StatelessWidget {
  const DeliveryDetailCards({super.key, required this.delivery});

  final Delivery delivery;

  @override
  Widget build(BuildContext context) {
    final parcel = delivery.parcel;
    final pickup = delivery.pickup;
    final dropOff = delivery.destination;
    return Column(
      spacing: 12,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _Summary(delivery: delivery),
        _Progress(delivery: delivery),
        if (delivery.status.isActive) AssignedDriverCard(delivery: delivery),
        _Section(
          title: 'Pickup information',
          icon: LucideIcons.locateFixed,
          expanded: true,
          summary: _address(pickup),
          subtitle: _window(context, pickup?.timeWindow),
          children: _contact(pickup, 'Sender'),
        ),
        _Section(
          title: 'Drop-off information',
          icon: LucideIcons.mapPin,
          summary: _address(dropOff),
          subtitle: _window(context, dropOff?.timeWindow),
          children: _contact(dropOff, 'Recipient'),
        ),
        _Section(
          title: 'Package information',
          icon: LucideIcons.package,
          summary: parcel == null
              ? _missing
              : '${_category(parcel.category)} · ${_number(parcel.weightKg)} kg',
          subtitle: parcel == null ? null : _dimensions(parcel),
          children: [if (parcel != null) Text(_value(parcel.description))],
        ),
      ],
    );
  }

  String _address(RecordedPoint? point) {
    final address = point?.address;
    if (address == null) return _missing;
    return _value(
      [
        address.street,
        address.city,
      ].map((part) => part.trim()).where((part) => part.isNotEmpty).join(', '),
    );
  }

  List<Widget> _contact(RecordedPoint? point, String label) {
    final contact = point?.contact;
    final address = point?.address;
    final instructions = point?.instructions?.trim() ?? '';
    final region = [address?.postalCode, address?.countryCode]
        .whereType<String>()
        .map((part) => part.trim())
        .where((part) => part.isNotEmpty)
        .join(' · ');
    return [
      if (region.isNotEmpty) Text(region),
      Text('$label: ${_value(contact?.fullName)}'),
      if (contact != null) Text(_value(contact.phoneNumber)),
      if (instructions.isNotEmpty) Text('Instructions: $instructions'),
    ];
  }

  String _category(ParcelCategory category) {
    final name = category.name;
    return '${name[0].toUpperCase()}${name.substring(1)}';
  }

  String _dimensions(Parcel parcel) {
    final sizes = [parcel.lengthCm, parcel.widthCm, parcel.heightCm];
    final handling = parcel.fragile ? 'Fragile' : 'Not fragile';
    return '${sizes.map(_number).join(' × ')} cm · $handling';
  }
}

class _Summary extends StatelessWidget {
  const _Summary({required this.delivery});

  final Delivery delivery;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final pending = delivery.status == DeliveryStatus.requested;
    final created = delivery.createdAt?.toLocal();
    final emphasis = theme.textTheme.titleMedium?.copyWith(
      fontWeight: FontWeight.w700,
      color: colors.primary,
    );
    return Card.outlined(
      margin: EdgeInsets.zero,
      color: colors.surface,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: 6,
          children: [
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: 8,
              runSpacing: 6,
              children: [
                Text('Delivery reference', style: theme.textTheme.labelLarge),
                DecoratedBox(
                  decoration: BoxDecoration(
                    color: pending && theme.brightness == Brightness.light
                        ? const Color(0xFFFFF1C4)
                        : colors.surfaceContainerHighest,
                    borderRadius: BorderRadius.circular(8),
                  ),
                  child: Padding(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 10,
                      vertical: 4,
                    ),
                    child: Text(
                      delivery.status.label,
                      style: theme.textTheme.labelLarge?.copyWith(
                        color: pending && theme.brightness == Brightness.light
                            ? const Color(0xFF914000)
                            : colors.onSurfaceVariant,
                      ),
                    ),
                  ),
                ),
              ],
            ),
            SelectableText(
              _value(delivery.reference),
              style: theme.textTheme.titleLarge?.copyWith(
                color: colors.primary,
                fontWeight: FontWeight.bold,
              ),
            ),
            if (created != null)
              Text(
                'Created on ${MaterialLocalizations.of(context).formatShortDate(created)}',
                style: theme.textTheme.bodySmall,
              ),
            const Divider(height: 12),
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: 10,
              children: [
                const Text('Delivery price'),
                Text(_price(delivery.price), style: emphasis),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _Progress extends StatelessWidget {
  const _Progress({required this.delivery});

  final Delivery delivery;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final cancelled = delivery.status == DeliveryStatus.cancelled;
    final cancellation = delivery.cancellation;
    final comment = cancellation?.comment?.trim() ?? '';
    return Card.outlined(
      margin: EdgeInsets.zero,
      color: colors.surface,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: 8,
          children: [
            Text('Delivery progress', style: theme.textTheme.titleSmall),
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Icon(
                  cancelled || delivery.status == DeliveryStatus.failed
                      ? Icons.cancel_outlined
                      : Icons.check_circle_outline,
                  size: 20,
                  color: colors.primary,
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(switch (delivery.status) {
                    DeliveryStatus.requested =>
                      'Request confirmed. Waiting for driver assignment.',
                    DeliveryStatus.scheduled =>
                      'A driver has been assigned to your delivery.',
                    DeliveryStatus.pickingUp =>
                      'The driver is on the way to the pickup.',
                    DeliveryStatus.inTransit =>
                      'The parcel is on its way to the recipient.',
                    DeliveryStatus.delivered =>
                      'The parcel was handed over to the recipient.',
                    DeliveryStatus.failed =>
                      'This delivery could not be completed.',
                    DeliveryStatus.cancelled =>
                      'This delivery has been cancelled.',
                  }),
                ),
              ],
            ),
            if (cancelled && cancellation != null) ...[
              Text('Reason: ${_reason(cancellation.reason)}'),
              if (comment.isNotEmpty) Text(comment),
            ],
          ],
        ),
      ),
    );
  }
}

/// Route, time windows and measurements stay visible when sections are closed.
class _Section extends StatefulWidget {
  const _Section({
    required this.title,
    required this.icon,
    required this.summary,
    required this.subtitle,
    required this.children,
    this.expanded = false,
  });

  final String title;
  final IconData icon;
  final String summary;
  final String? subtitle;
  final List<Widget> children;
  final bool expanded;

  @override
  State<_Section> createState() => _SectionState();
}

class _SectionState extends State<_Section> {
  late bool _expanded = widget.expanded;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final canExpand = widget.children.isNotEmpty;
    return Card.outlined(
      margin: EdgeInsets.zero,
      clipBehavior: Clip.antiAlias,
      color: colors.surface,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(
            button: canExpand,
            expanded: canExpand ? _expanded : null,
            child: InkWell(
              onTap: canExpand
                  ? () => setState(() => _expanded = !_expanded)
                  : null,
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 13,
                ),
                child: Row(
                  children: [
                    Icon(widget.icon, size: 20, color: colors.primary),
                    const SizedBox(width: 10),
                    Expanded(
                      child: Text(
                        widget.title,
                        style: theme.textTheme.titleSmall,
                      ),
                    ),
                    if (canExpand)
                      Icon(
                        _expanded
                            ? LucideIcons.chevronDown
                            : LucideIcons.chevronRight,
                        size: 18,
                        color: colors.primary,
                      ),
                  ],
                ),
              ),
            ),
          ),
          const Divider(height: 1, indent: 14, endIndent: 14),
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 10, 16, 14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: 5,
              children: [
                Text(widget.summary),
                if (widget.subtitle != null)
                  Text(widget.subtitle!, style: theme.textTheme.bodySmall),
                if (_expanded) ...widget.children,
              ],
            ),
          ),
        ],
      ),
    );
  }
}
