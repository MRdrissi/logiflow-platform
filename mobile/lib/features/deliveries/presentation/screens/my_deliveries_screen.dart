import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart' show ScrollDirection;
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../data/delivery_repository.dart';
import '../../domain/delivery.dart';
import '../../domain/delivery_requests.dart';
import '../delivery_list_controller.dart';
import '../delivery_list_filters.dart';
import '../widgets/delivery_filters_sheet.dart';
import '../widgets/delivery_list_card.dart';

/// The client workspace provides the app bar, navigation and bounded height.
class MyDeliveriesScreen extends StatefulWidget {
  final DeliveryRepository deliveries;
  final DeliveryTab initialTab;
  final int deliveryRevision;
  final Future<void> Function(Delivery delivery) onViewDelivery;

  const MyDeliveriesScreen({
    super.key,
    required this.deliveries,
    required this.onViewDelivery,
    this.initialTab = DeliveryTab.all,
    this.deliveryRevision = 0,
  });

  @override
  State<MyDeliveriesScreen> createState() => _MyDeliveriesScreenState();
}

class _MyDeliveriesScreenState extends State<MyDeliveriesScreen> {
  final _search = TextEditingController();
  final _scroll = ScrollController(keepScrollOffset: false);
  late DeliveryListController _list;
  String? _expandedId;
  bool _openingDetails = false;
  bool _showingFilters = false;

  @override
  void initState() {
    super.initState();
    _start();
    _scroll.addListener(_onScroll);
  }

  void _start() {
    _list = DeliveryListController(
      widget.deliveries,
      initialFilters: DeliveryListFilters(tab: widget.initialTab),
    );
    unawaited(_list.refresh());
  }

  @override
  void didUpdateWidget(MyDeliveriesScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.deliveries != widget.deliveries) {
      _list.dispose();
      _expandedId = null;
      _search.clear();
      _start();
    } else if (oldWidget.deliveryRevision != widget.deliveryRevision) {
      // Invalidate the old rows after cancellation, keeping search and filters.
      _expandedId = null;
      if (_list.phase != DeliveryListPhase.invalidSearch) {
        unawaited(_list.applyFilters(_list.filters));
      }
    }
  }

  @override
  void dispose() {
    _scroll.dispose();
    _search.dispose();
    _list.dispose();
    super.dispose();
  }

  void _onScroll() {
    final position = _scroll.position;
    if (position.userScrollDirection == ScrollDirection.reverse &&
        position.extentAfter < 180 &&
        _list.canLoadMore) {
      unawaited(_list.loadMore());
    }
  }

  void _restart() {
    _expandedId = null;
    if (_scroll.hasClients && _scroll.offset > 0) _scroll.jumpTo(0);
  }

  void _changeSearch(String text) {
    if (_list.phase != DeliveryListPhase.invalidSearch &&
        text.trim() == _list.filters.search) {
      return;
    }
    _restart();
    _list.setSearch(text);
  }

  void _changeTab(DeliveryTab tab) {
    if (tab == _list.filters.tab) return;
    FocusScope.of(context).unfocus();
    _restart();
    unawaited(_list.selectTab(tab));
  }

  Future<void> _filters() async {
    if (_showingFilters) return;
    _showingFilters = true;
    final list = _list;
    try {
      final result = await showDeliveryFilters(context, initial: list.filters);
      if (!mounted || list != _list || result == null) return;
      _restart();
      unawaited(list.applyFilters(result));
    } finally {
      _showingFilters = false;
    }
  }

  void _clearCriteria() {
    _search.clear();
    _restart();
    unawaited(_list.applyFilters(DeliveryListFilters(tab: _list.filters.tab)));
  }

  Future<void> _view(Delivery delivery) async {
    if (_openingDetails) return;
    FocusScope.of(context).unfocus();
    setState(() => _openingDetails = true);
    try {
      await widget.onViewDelivery(delivery);
    } finally {
      if (mounted) setState(() => _openingDetails = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: _list,
      builder: (context, _) {
        final rows = _list.items;
        final phase = _list.phase;
        final error = _list.error;
        return RefreshIndicator(
          onRefresh: _list.refresh,
          child: CustomScrollView(
            controller: _scroll,
            physics: const AlwaysScrollableScrollPhysics(),
            keyboardDismissBehavior: ScrollViewKeyboardDismissBehavior.onDrag,
            slivers: [
              SliverToBoxAdapter(child: _header(context)),
              if (phase == DeliveryListPhase.refreshing)
                const SliverToBoxAdapter(child: LinearProgressIndicator()),
              if (error != null && !_list.failedToLoadMore)
                SliverToBoxAdapter(child: _failure(error)),
              if (rows.isNotEmpty)
                SliverPadding(
                  padding: const EdgeInsets.symmetric(horizontal: 16),
                  sliver: SliverList.builder(
                    itemCount: rows.length,
                    itemBuilder: (context, index) {
                      final delivery = rows[index];
                      final expanded = delivery.id == _expandedId;
                      return Padding(
                        key: ValueKey(delivery.id),
                        padding: const EdgeInsets.only(bottom: 10),
                        child: DeliveryListCard(
                          delivery: delivery,
                          expanded: expanded,
                          onToggle: () => setState(() {
                            _expandedId = expanded ? null : delivery.id;
                          }),
                          onViewDelivery: _openingDetails ? null : _view,
                        ),
                      );
                    },
                  ),
                ),
              if (_list.isEmpty) SliverToBoxAdapter(child: _empty()),
              if (error != null && _list.failedToLoadMore)
                SliverToBoxAdapter(child: _failure(error)),
              if (phase == DeliveryListPhase.loading ||
                  phase == DeliveryListPhase.waitingForSearch ||
                  phase == DeliveryListPhase.loadingMore)
                const SliverToBoxAdapter(
                  child: Padding(
                    padding: EdgeInsets.all(24),
                    child: Center(
                      child: CircularProgressIndicator(
                        semanticsLabel: 'Loading deliveries',
                      ),
                    ),
                  ),
                ),
              if (_list.canLoadMore)
                SliverToBoxAdapter(
                  child: Center(
                    child: OutlinedButton(
                      onPressed: _list.loadMore,
                      child: const Text('Load more'),
                    ),
                  ),
                ),
              const SliverToBoxAdapter(child: SizedBox(height: 20)),
            ],
          ),
        );
      },
    );
  }

  Widget _header(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final filters = _list.filters;
    final phase = _list.phase;
    final total = _list.totalElements;
    final canRefresh =
        phase == DeliveryListPhase.ready || phase == DeliveryListPhase.failed;
    final invalid = phase == DeliveryListPhase.invalidSearch;
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 10),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Expanded(
                child: Semantics(
                  header: true,
                  child: Text(
                    'My deliveries',
                    style: theme.textTheme.headlineSmall?.copyWith(
                      fontWeight: FontWeight.bold,
                    ),
                  ),
                ),
              ),
              IconButton(
                tooltip: 'Refresh deliveries',
                onPressed: canRefresh ? _list.refresh : null,
                icon: const Icon(LucideIcons.refreshCw, size: 20),
              ),
            ],
          ),
          Text(
            'Manage and track your deliveries.',
            style: theme.textTheme.bodyMedium?.copyWith(
              color: colors.onSurfaceVariant,
            ),
          ),
          const SizedBox(height: 16),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(
                child: ValueListenableBuilder<TextEditingValue>(
                  valueListenable: _search,
                  builder: (context, text, _) => TextField(
                    controller: _search,
                    onChanged: _changeSearch,
                    textInputAction: TextInputAction.search,
                    onSubmitted: (_) {
                      if (_list.phase == DeliveryListPhase.waitingForSearch) {
                        unawaited(_list.refresh());
                      }
                    },
                    decoration: InputDecoration(
                      hintText: 'Search deliveries…',
                      border: OutlineInputBorder(
                        borderRadius: BorderRadius.circular(12),
                      ),
                      prefixIcon: const Icon(LucideIcons.search, size: 19),
                      errorText: invalid
                          ? 'Use at most ${DeliveryListFilters.maxSearchLength} characters.'
                          : null,
                      errorMaxLines: 5,
                      suffixIcon: text.text.isEmpty
                          ? null
                          : IconButton(
                              tooltip: 'Clear search',
                              onPressed: () {
                                _search.clear();
                                _changeSearch('');
                              },
                              icon: const Icon(LucideIcons.x, size: 18),
                            ),
                    ),
                  ),
                ),
              ),
              const SizedBox(width: 10),
              IconButton.outlined(
                tooltip: 'Filters',
                onPressed: invalid ? null : _filters,
                style: IconButton.styleFrom(
                  minimumSize: const Size(52, 56),
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(12),
                  ),
                  foregroundColor: colors.primary,
                ),
                icon: Badge(
                  isLabelVisible: filters.hasAdvancedFilters,
                  child: const Icon(LucideIcons.slidersHorizontal, size: 20),
                ),
              ),
            ],
          ),
          const SizedBox(height: 12),
          _Tabs(current: filters.tab, onChanged: _changeTab),
          if (phase == DeliveryListPhase.ready || _list.items.isNotEmpty) ...[
            const SizedBox(height: 12),
            DefaultTextStyle(
              style: theme.textTheme.bodySmall!.copyWith(
                color: colors.onSurfaceVariant,
              ),
              child: Wrap(
                alignment: WrapAlignment.spaceBetween,
                spacing: 10,
                runSpacing: 4,
                children: [
                  Semantics(
                    liveRegion: true,
                    child: Text(
                      total == 1 ? '1 delivery' : '$total deliveries',
                    ),
                  ),
                  Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(
                        filters.ascending
                            ? LucideIcons.arrowUp
                            : LucideIcons.arrowDown,
                        size: 15,
                        color: colors.onSurfaceVariant,
                      ),
                      const SizedBox(width: 5),
                      Flexible(
                        child: Text(
                          filters.ascending ? 'Oldest first' : 'Most recent',
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ],
        ],
      ),
    );
  }

  Widget _empty() {
    final filters = _list.filters;
    final filtered =
        filters.search.isNotEmpty ||
        filters.statuses.isNotEmpty ||
        filters.period != DeliveryPeriod.allTime;
    final title = filtered
        ? 'No matching deliveries'
        : switch (filters.tab) {
            DeliveryTab.all => 'No deliveries yet',
            DeliveryTab.active => 'No active deliveries',
            DeliveryTab.history => 'No past deliveries',
          };
    return _Notice(
      icon: filtered ? LucideIcons.searchX : LucideIcons.packageOpen,
      message: title,
      action: filtered ? 'Clear search and filters' : null,
      onPressed: filtered ? _clearCriteria : null,
    );
  }

  Widget _failure(DeliveryException error) {
    final message = switch (error.failure) {
      DeliveryFailure.unauthorized =>
        'Your session has expired. Please sign in again.',
      DeliveryFailure.forbidden => 'You cannot access these deliveries.',
      DeliveryFailure.network => 'Check your connection and try again.',
      DeliveryFailure.validation => 'Check your search and filters.',
      _ when _list.failedToLoadMore => 'Could not load more deliveries.',
      _ when _list.items.isNotEmpty => 'Could not refresh deliveries.',
      _ => 'Could not load deliveries.',
    };
    return _Notice(
      icon: LucideIcons.circleAlert,
      message: message,
      action: 'Retry',
      onPressed: _list.retry,
    );
  }
}

class _Tabs extends StatelessWidget {
  final DeliveryTab current;
  final ValueChanged<DeliveryTab> onChanged;
  const _Tabs({required this.current, required this.onChanged});

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    Widget button(DeliveryTab tab) {
      final selected = current == tab;
      return Semantics(
        selected: selected,
        child: TextButton(
          style: TextButton.styleFrom(
            padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 8),
            foregroundColor: selected ? colors.onPrimary : colors.onSurface,
            backgroundColor: selected ? colors.primary : null,
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(10),
            ),
          ),
          onPressed: () => onChanged(tab),
          child: Text(switch (tab) {
            DeliveryTab.all => 'All',
            DeliveryTab.active => 'Active',
            DeliveryTab.history => 'History',
          }),
        ),
      );
    }

    return DecoratedBox(
      decoration: BoxDecoration(
        color: colors.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Padding(
        padding: const EdgeInsets.all(3),
        child: LayoutBuilder(
          builder: (context, constraints) {
            final fontSize = MediaQuery.textScalerOf(context).scale(14);
            if (constraints.maxWidth < fontSize * 16) {
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: DeliveryTab.values.map(button).toList(),
              );
            }
            return Row(
              children: [
                for (final tab in DeliveryTab.values)
                  Expanded(child: button(tab)),
              ],
            );
          },
        ),
      ),
    );
  }
}

class _Notice extends StatelessWidget {
  final IconData icon;
  final String message;
  final String? action;
  final VoidCallback? onPressed;
  const _Notice({
    required this.icon,
    required this.message,
    this.action,
    this.onPressed,
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 28),
      child: Column(
        spacing: 12,
        children: [
          Icon(icon, size: 34, color: theme.colorScheme.primary),
          Semantics(
            liveRegion: true,
            child: Text(
              message,
              textAlign: TextAlign.center,
              style: theme.textTheme.titleMedium,
            ),
          ),
          if (action != null)
            OutlinedButton(
              onPressed: onPressed,
              child: Text(action!, textAlign: TextAlign.center),
            ),
        ],
      ),
    );
  }
}
