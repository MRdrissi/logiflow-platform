import 'package:flutter/material.dart';

import '../../../../core/theme/app_theme.dart';
import '../../domain/driver_history.dart';
import '../driver_labels.dart';
import 'status_chip.dart';

/// How an operation of the history ended.
class OutcomeChip extends StatelessWidget {
  const OutcomeChip(this.outcome, {super.key, this.isRoute = false});

  final HistoryOutcome outcome;
  final bool isRoute;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final (color, background) = switch (outcome) {
      HistoryOutcome.completed => (AppTheme.success, AppTheme.successContainer),
      HistoryOutcome.failed => (colors.onErrorContainer, colors.errorContainer),
      HistoryOutcome.transferred => (
        AppTheme.warning,
        AppTheme.warningContainer,
      ),
      HistoryOutcome.reassigned || HistoryOutcome.cancelled => (
        colors.onSurfaceVariant,
        colors.surfaceContainerHighest,
      ),
    };
    return StatusChip(
      outcome == HistoryOutcome.completed && !isRoute
          ? 'Delivered'
          : outcomeLabel(outcome),
      color: color,
      background: background,
    );
  }
}
