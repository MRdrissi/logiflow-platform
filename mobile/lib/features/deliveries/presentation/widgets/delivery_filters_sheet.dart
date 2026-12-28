import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../domain/delivery.dart';
import '../delivery_list_filters.dart';

/// Only "Apply filters" returns a new selection. Dismissing returns null.
Future<DeliveryListFilters?> showDeliveryFilters(
  BuildContext context, {
  required DeliveryListFilters initial,
}) {
  FocusScope.of(context).unfocus();
  return showModalBottomSheet<DeliveryListFilters>(
    context: context,
    isScrollControlled: true,
    useSafeArea: true,
    showDragHandle: true,
    backgroundColor: Theme.of(context).colorScheme.surface,
    constraints: BoxConstraints(
      maxWidth: 600,
      maxHeight: MediaQuery.sizeOf(context).height * .94,
    ),
    builder: (_) => _DeliveryFiltersSheet(initial: initial),
  );
}

class _DeliveryFiltersSheet extends StatefulWidget {
  final DeliveryListFilters initial;
  const _DeliveryFiltersSheet({required this.initial});

  @override
  State<_DeliveryFiltersSheet> createState() => _DeliveryFiltersSheetState();
}

class _DeliveryFiltersSheetState extends State<_DeliveryFiltersSheet> {
  late Set<DeliveryStatus> _statuses;
  late DeliveryPeriod _period;
  late bool _ascending;
  DateTime? _from;
  DateTime? _to;

  @override
  void initState() {
    super.initState();
    _read(widget.initial);
  }

  void _read(DeliveryListFilters filters) {
    _statuses = {...filters.statuses};
    _period = filters.period;
    _ascending = filters.ascending;
    _from = filters.fromDay;
    _to = filters.toDay;
  }

  String? get _dateError {
    if (_period != DeliveryPeriod.custom) return null;
    final from = _from;
    final to = _to;
    if (from == null && to == null) {
      return 'Choose a start date or an end date.';
    }
    if (from != null && to != null && from.isAfter(to)) {
      return 'The start date must be on or before the end date.';
    }
    return null;
  }

  void _apply() {
    if (_dateError != null || ModalRoute.of(context)?.isCurrent != true) return;
    Navigator.of(context).pop(
      DeliveryListFilters(
        tab: widget.initial.tab,
        search: widget.initial.search,
        statuses: _statuses,
        period: _period,
        fromDay: _from,
        toDay: _to,
        ascending: _ascending,
      ),
    );
  }

  Future<void> _pickDate(bool start) async {
    final date = await showDatePicker(
      context: context,
      helpText: start ? 'Start date' : 'End date',
      initialDate: (start ? _from ?? _to : _to ?? _from) ?? DateTime.now(),
      firstDate: DateTime(1),
      lastDate: DateTime(9999, 12, 31),
    );
    if (!mounted || date == null) return;
    _setDate(start, date);
  }

  void _setDate(bool start, DateTime? value) {
    setState(() {
      if (start) {
        _from = value;
      } else {
        _to = value;
      }
    });
  }

  Widget _dateField({required bool start}) {
    final date = start ? _from : _to;
    final label = start ? 'Start date' : 'End date';
    return Row(
      children: [
        Expanded(
          child: OutlinedButton.icon(
            style: OutlinedButton.styleFrom(
              alignment: AlignmentDirectional.centerStart,
              minimumSize: const Size(0, 48),
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(12),
              ),
            ),
            onPressed: () => _pickDate(start),
            icon: const Icon(LucideIcons.calendarDays, size: 18),
            label: Text(
              date == null
                  ? label
                  : '$label · ${MaterialLocalizations.of(context).formatShortDate(date)}',
            ),
          ),
        ),
        if (date != null)
          IconButton(
            tooltip: start ? 'Clear start date' : 'Clear end date',
            icon: const Icon(LucideIcons.x, size: 18),
            onPressed: () => _setDate(start, null),
          ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final error = _dateError;
    Widget heading(String label) => Semantics(
      header: true,
      child: Text(
        label,
        style: theme.textTheme.titleSmall?.copyWith(
          fontWeight: FontWeight.bold,
        ),
      ),
    );

    return SafeArea(
      top: false,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Flexible(
            child: SingleChildScrollView(
              padding: const EdgeInsets.symmetric(horizontal: 20),
              child: ListTileTheme.merge(
                contentPadding: EdgeInsets.zero,
                horizontalTitleGap: 6,
                minVerticalPadding: 4,
                minTileHeight: 48,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Wrap(
                      alignment: WrapAlignment.spaceBetween,
                      crossAxisAlignment: WrapCrossAlignment.center,
                      children: [
                        Semantics(
                          header: true,
                          child: Text(
                            'Filters',
                            style: theme.textTheme.titleLarge?.copyWith(
                              fontWeight: FontWeight.bold,
                            ),
                          ),
                        ),
                        TextButton(
                          onPressed: () => setState(
                            () => _read(widget.initial.resetAdvanced()),
                          ),
                          child: const Text('Reset'),
                        ),
                      ],
                    ),
                    const Divider(height: 16),
                    heading('Delivery status'),
                    CheckboxListTile(
                      controlAffinity: ListTileControlAffinity.leading,
                      title: const Text('All statuses'),
                      value: _statuses.isEmpty,
                      onChanged: (_) => setState(_statuses.clear),
                    ),
                    for (final status in DeliveryStatus.values)
                      CheckboxListTile(
                        controlAffinity: ListTileControlAffinity.leading,
                        title: Text(switch (status) {
                          DeliveryStatus.requested => 'Pending',
                          DeliveryStatus.cancelled => 'Cancelled',
                        }),
                        value: _statuses.contains(status),
                        onChanged: (checked) => setState(() {
                          if (checked == true) {
                            _statuses.add(status);
                          } else {
                            _statuses.remove(status);
                          }
                        }),
                      ),
                    const Divider(height: 20),
                    heading('Date range'),
                    RadioGroup<DeliveryPeriod>(
                      groupValue: _period,
                      onChanged: (period) {
                        if (period != null) setState(() => _period = period);
                      },
                      child: Column(
                        children: [
                          for (final period in DeliveryPeriod.values)
                            RadioListTile<DeliveryPeriod>(
                              value: period,
                              title: Text(switch (period) {
                                DeliveryPeriod.allTime => 'All time',
                                DeliveryPeriod.last7Days => 'Last 7 days',
                                DeliveryPeriod.last30Days => 'Last 30 days',
                                DeliveryPeriod.custom => 'Custom range',
                              }),
                            ),
                        ],
                      ),
                    ),
                    if (_period == DeliveryPeriod.custom) ...[
                      _dateField(start: true),
                      const SizedBox(height: 8),
                      _dateField(start: false),
                    ],
                    const Divider(height: 20),
                    heading('Sort by'),
                    RadioGroup<bool>(
                      groupValue: _ascending,
                      onChanged: (value) {
                        if (value != null) setState(() => _ascending = value);
                      },
                      child: const Column(
                        children: [
                          RadioListTile<bool>(
                            value: false,
                            title: Text('Most recent'),
                          ),
                          RadioListTile<bool>(
                            value: true,
                            title: Text('Oldest first'),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 8, 20, 16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (error != null)
                  Semantics(
                    liveRegion: true,
                    child: Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Text(
                        error,
                        style: theme.textTheme.bodySmall?.copyWith(
                          color: theme.colorScheme.error,
                        ),
                      ),
                    ),
                  ),
                FilledButton(
                  onPressed: error == null ? _apply : null,
                  child: const Text(
                    'Apply filters',
                    textAlign: TextAlign.center,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
