import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../data/delivery_repository.dart';
import '../../domain/delivery.dart';
import '../delivery_detail_controller.dart';
import '../widgets/delivery_detail_cards.dart';
import '../widgets/delivery_timeline.dart';

/// All entry points supply the internal ID. Only the authenticated detail
/// response can supply the data displayed here or a version for CLI-07.
class DeliveryDetailScreen extends StatefulWidget {
  const DeliveryDetailScreen({
    super.key,
    required this.deliveryId,
    required this.deliveries,
    this.onCancel,
  });

  final String deliveryId;
  final DeliveryRepository deliveries;

  /// CLI-07 returns true when the detail must be fetched again.
  final Future<bool> Function(Delivery delivery)? onCancel;

  @override
  State<DeliveryDetailScreen> createState() => _DeliveryDetailScreenState();
}

class _DeliveryDetailScreenState extends State<DeliveryDetailScreen> {
  late DeliveryDetailController _controller;
  bool _openingCancellation = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _controller = DeliveryDetailController(
      widget.deliveries,
      widget.deliveryId,
    );
    unawaited(_controller.refresh());
  }

  @override
  void didUpdateWidget(DeliveryDetailScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.deliveryId != widget.deliveryId ||
        oldWidget.deliveries != widget.deliveries) {
      _controller.dispose();
      _openingCancellation = false;
      _load();
    }
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  Future<void> _openCancellation() async {
    final model = _controller;
    final current = model.delivery;
    final open = widget.onCancel;
    if (open == null ||
        current == null ||
        !model.canCancel ||
        _openingCancellation) {
      return;
    }
    setState(() => _openingCancellation = true);
    try {
      final refresh = await open(current);
      if (refresh && mounted && model == _controller) {
        await model.refresh();
        if (mounted && model == _controller) _explainRefusal(model);
      }
    } finally {
      if (mounted && model == _controller) {
        setState(() => _openingCancellation = false);
      }
    }
  }

  /// The server refused because the driver left first. Only the fresh status
  /// can prove it: the conflict itself has other causes, such as an assignment.
  void _explainRefusal(DeliveryDetailController model) {
    if (model.detailError != null ||
        (model.delivery?.status != DeliveryStatus.pickingUp &&
            model.delivery?.status != DeliveryStatus.inTransit &&
            model.delivery?.status != DeliveryStatus.delivered &&
            model.delivery?.status != DeliveryStatus.failed)) {
      return;
    }
    ScaffoldMessenger.of(context)
      ..clearSnackBars()
      ..showSnackBar(
        const SnackBar(
          content: Text(
            'The driver has left for the pickup. This delivery can no longer be cancelled.',
          ),
        ),
      );
  }

  @override
  Widget build(BuildContext context) {
    final model = _controller;
    return ListenableBuilder(
      listenable: model,
      builder: (context, _) {
        final delivery = model.delivery;
        final error = model.detailError;
        final allowRefresh = !_openingCancellation && !model.busy;
        return Scaffold(
          appBar: AppBar(
            title: const Text('Delivery details'),
            actions: [
              if (delivery != null)
                IconButton(
                  tooltip: 'Refresh delivery',
                  onPressed: allowRefresh ? model.refresh : null,
                  icon: const Icon(Icons.refresh),
                ),
            ],
          ),
          body: SafeArea(
            child: Align(
              alignment: Alignment.topCenter,
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 620),
                child: delivery == null
                    ? error == null
                          ? const Center(
                              child: CircularProgressIndicator(
                                semanticsLabel: 'Loading delivery details',
                              ),
                            )
                          : _DetailError(error: error, onRetry: model.retry)
                    : RefreshIndicator(
                        onRefresh: () async {
                          if (allowRefresh) await model.refresh();
                        },
                        child: SingleChildScrollView(
                          key: ObjectKey(model),
                          physics: const AlwaysScrollableScrollPhysics(),
                          padding: const EdgeInsets.all(16),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.stretch,
                            children: [
                              if (model.loadingDetail)
                                const LinearProgressIndicator(),
                              if (error != null)
                                _DetailError(
                                  error: error,
                                  onRetry: model.retry,
                                ),
                              DeliveryDetailCards(
                                delivery: delivery,
                                events: model.events,
                              ),
                              const SizedBox(height: 12),
                              DeliveryTimeline(
                                events: model.events,
                                loading: model.loadingHistory,
                                hasError: model.historyError != null,
                                onRetry: model.retry,
                              ),
                            ],
                          ),
                        ),
                      ),
              ),
            ),
          ),
          bottomNavigationBar: _bottomBar(model),
        );
      },
    );
  }

  /// One action at most, as in CLI-05. Contacting the driver stays in the card.
  Widget? _bottomBar(DeliveryDetailController model) {
    final Widget action;
    if (widget.onCancel != null && model.canCancel) {
      action = OutlinedButton(
        onPressed: _openingCancellation ? null : _openCancellation,
        style: OutlinedButton.styleFrom(
          foregroundColor: Theme.of(context).colorScheme.error,
          minimumSize: const Size(0, 48),
        ),
        child: const Text('Cancel delivery'),
      );
    } else if (model.delivery?.status.isTrackable ?? false) {
      // CLI-06 belongs to EPIC-05, which will activate this button.
      action = const FilledButton(
        onPressed: null,
        child: Text('Track delivery (coming soon)'),
      );
    } else if (model.delivery?.status == DeliveryStatus.delivered) {
      action = const _CompletedBanner();
    } else {
      return null;
    }
    return SafeArea(
      top: false,
      minimum: const EdgeInsets.all(16),
      child: Center(
        heightFactor: 1,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 588),
          child: SizedBox(width: double.infinity, child: action),
        ),
      ),
    );
  }
}

class _CompletedBanner extends StatelessWidget {
  const _CompletedBanner();

  @override
  Widget build(BuildContext context) {
    return DecoratedBox(
      decoration: BoxDecoration(
        color: AppTheme.successContainer,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Row(
          mainAxisAlignment: MainAxisAlignment.center,
          spacing: 8,
          children: [
            const Icon(LucideIcons.check, size: 20, color: AppTheme.success),
            Flexible(
              child: Text(
                'Delivery completed',
                style: Theme.of(context).textTheme.labelLarge
                    ?.copyWith(color: AppTheme.success),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _DetailError extends StatelessWidget {
  const _DetailError({required this.error, required this.onRetry});

  final DeliveryFailure error;
  final Future<void> Function() onRetry;

  @override
  Widget build(BuildContext context) {
    final (message, retry) = switch (error) {
      DeliveryFailure.unauthorized => ('Please sign in again.', false),
      DeliveryFailure.forbidden => ('You cannot access this delivery.', false),
      DeliveryFailure.notFound => ('Delivery not found.', false),
      _ => ('Could not load the latest delivery details.', true),
    };
    return Semantics(
      liveRegion: true,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(message, textAlign: TextAlign.center),
            if (retry)
              TextButton(onPressed: onRetry, child: const Text('Retry')),
          ],
        ),
      ),
    );
  }
}
