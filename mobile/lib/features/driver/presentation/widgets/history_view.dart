import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../domain/driver_history.dart';
import '../driver_labels.dart';
import '../history_controller.dart';
import 'failure_card.dart';
import 'outcome_chip.dart';
import 'view_header.dart';

/// DRV-08, view A. Reads the operations that have ended, and changes nothing.
class HistoryView extends StatefulWidget {
  const HistoryView({
    super.key,
    required this.controller,
    required this.driverName,
    required this.onOpen,
  });

  final HistoryController controller;
  final String? driverName;
  final ValueChanged<HistoryEntry> onOpen;

  @override
  State<HistoryView> createState() => _HistoryViewState();
}

class _HistoryViewState extends State<HistoryView> {
  static const _typingDelay = Duration(milliseconds: 400);

  late final _search = TextEditingController(
    text: widget.controller.filter.search,
  );
  Timer? _typing;

  @override
  void dispose() {
    _typing?.cancel();
    _search.dispose();
    super.dispose();
  }

  void _onSearch() {
    _typing?.cancel();
    _typing = Timer(_typingDelay, _applySearch);
  }

  void _applySearch() {
    final filter = widget.controller.filter;
    _apply(month: filter.month, outcome: filter.outcome);
  }

  void _apply({DateTime? month, HistoryOutcome? outcome}) {
    _typing?.cancel();
    unawaited(
      widget.controller.apply(
        HistoryFilter(
          search: _search.text.trim(),
          month: month,
          outcome: outcome,
        ),
      ),
    );
  }

  void _reset() {
    _search.clear();
    _apply();
  }

  @override
  Widget build(BuildContext context) {
    final controller = widget.controller;
    return ListenableBuilder(
      listenable: controller,
      builder: (context, _) {
        final entries = controller.entries;
        final failure = controller.failure;
        final filtered = !controller.filter.isEmpty;
        return RefreshIndicator(
          onRefresh: controller.refresh,
          child: SingleChildScrollView(
            // Found again after the details.
            key: const PageStorageKey('driver-history'),
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ViewHeader(
                  title: 'History',
                  subtitle: [?widget.driverName, 'My activity'].join(' · '),
                ),
                ..._criteria(controller.filter),
                if (filtered)
                  Align(
                    alignment: Alignment.centerLeft,
                    child: TextButton.icon(
                      onPressed: _reset,
                      icon: const Icon(LucideIcons.rotateCcw, size: 20),
                      label: const Text('Reset filters'),
                    ),
                  ),
                const SizedBox(height: 12),
                if (entries != null && entries.isNotEmpty)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Text(
                      'Recent activity',
                      style: Theme.of(context).textTheme.titleMedium
                          ?.copyWith(fontWeight: FontWeight.w700),
                    ),
                  ),
                for (final entry in entries ?? const <HistoryEntry>[])
                  _EntryCard(entry, onOpen: widget.onOpen),
                if (entries != null && entries.isEmpty)
                  _Empty(filtered: filtered),
                if (failure != null)
                  FailureCard(
                    message: driverFailureMessage(failure),
                    onRetry: controller.refresh,
                  )
                else if (controller.loading)
                  const LinearProgressIndicator(
                    semanticsLabel: 'Loading your history',
                  )
                else if (controller.hasMore)
                  OutlinedButton(
                    onPressed: controller.loadMore,
                    child: const Text('Show more'),
                  ),
              ],
            ),
          ),
        );
      },
    );
  }

  List<Widget> _criteria(HistoryFilter filter) {
    final now = DateTime.now();
    final months = [
      for (var i = 0; i < 12; i++) DateTime(now.year, now.month - i),
    ];
    final localizations = MaterialLocalizations.of(context);
    return [
      TextField(
        controller: _search,
        maxLength: 100,
        autocorrect: false,
        textInputAction: TextInputAction.search,
        onChanged: (_) => _onSearch(),
        onSubmitted: (_) => _applySearch(),
        decoration: const InputDecoration(
          labelText: 'Search by reference',
          prefixIcon: Icon(LucideIcons.search, size: 20),
          border: OutlineInputBorder(),
          counterText: '',
        ),
      ),
      const SizedBox(height: 12),
      DropdownButtonFormField<DateTime?>(
        // A field keeps its value: a reset needs another field.
        key: ValueKey(('month', filter.month)),
        initialValue: months.contains(filter.month) ? filter.month : null,
        isExpanded: true,
        decoration: const InputDecoration(
          labelText: 'Period',
          border: OutlineInputBorder(),
        ),
        items: [
          const DropdownMenuItem(value: null, child: Text('All dates')),
          for (final month in months)
            DropdownMenuItem(
              value: month,
              child: Text(localizations.formatMonthYear(month)),
            ),
        ],
        onChanged: (month) => _apply(month: month, outcome: filter.outcome),
      ),
      const SizedBox(height: 12),
      DropdownButtonFormField<HistoryOutcome?>(
        key: ValueKey(('outcome', filter.outcome)),
        initialValue: filter.outcome,
        isExpanded: true,
        decoration: const InputDecoration(
          labelText: 'Outcome',
          border: OutlineInputBorder(),
        ),
        items: [
          const DropdownMenuItem(value: null, child: Text('All outcomes')),
          for (final outcome in HistoryOutcome.values)
            DropdownMenuItem(
              value: outcome,
              child: Text(outcomeLabel(outcome)),
            ),
        ],
        onChanged: (outcome) => _apply(month: filter.month, outcome: outcome),
      ),
    ];
  }
}

class _EntryCard extends StatelessWidget {
  const _EntryCard(this.entry, {required this.onOpen});

  final HistoryEntry entry;
  final ValueChanged<HistoryEntry> onOpen;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final isRoute = entry.deliveryId == null;
    final stops = entry.completedStops;
    return Card.outlined(
      margin: const EdgeInsets.only(bottom: 8),
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        // The deliveries of a route have their own entries.
        onTap: isRoute ? null : () => onOpen(entry),
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Row(
            children: [
              Icon(
                isRoute ? LucideIcons.route : LucideIcons.package,
                color: theme.colorScheme.primary,
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      isRoute ? entry.reference : '#${entry.reference}',
                      style: theme.textTheme.titleSmall?.copyWith(
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      [
                        dayLabel(entry.endedAt.toLocal()),
                        isRoute
                            ? '$stops ${stops == 1 ? 'stop' : 'stops'} completed'
                            : '${entry.pickupCity} → ${entry.destinationCity}',
                      ].join(' · '),
                      style: theme.textTheme.bodyMedium?.copyWith(
                        color: theme.colorScheme.onSurfaceVariant,
                      ),
                    ),
                    const SizedBox(height: 8),
                    OutcomeChip(entry.outcome, isRoute: isRoute),
                  ],
                ),
              ),
              if (!isRoute) const Icon(LucideIcons.chevronRight, size: 20),
            ],
          ),
        ),
      ),
    );
  }
}

class _Empty extends StatelessWidget {
  const _Empty({required this.filtered});

  final bool filtered;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 24),
      child: Column(
        children: [
          Icon(
            LucideIcons.history,
            size: 48,
            color: Theme.of(context).colorScheme.primary,
          ),
          const SizedBox(height: 16),
          Text(
            filtered
                ? 'No operation matches your filters.'
                : 'No operation has ended yet.\n'
                      'Your deliveries and routes appear here once they end.',
            textAlign: TextAlign.center,
          ),
        ],
      ),
    );
  }
}
