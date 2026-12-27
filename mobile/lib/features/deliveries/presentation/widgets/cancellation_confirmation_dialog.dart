import 'package:flutter/material.dart';

import '../delivery_cancellation_controller.dart';

/// CLI-07-B. The form owns the controller until this dialog closes.
class CancellationConfirmationDialog extends StatefulWidget {
  const CancellationConfirmationDialog._({
    required this.controller,
    required this.reasonLabel,
  });

  final DeliveryCancellationController controller;
  final String reasonLabel;

  static Future<void> show(
    BuildContext context, {
    required DeliveryCancellationController controller,
    required String reasonLabel,
  }) async {
    if (controller.phase != CancellationPhase.reviewing) return;
    await showDialog<void>(
      context: context,
      useRootNavigator: false,
      barrierDismissible: false,
      builder: (_) => CancellationConfirmationDialog._(
        controller: controller,
        reasonLabel: reasonLabel,
      ),
    );
  }

  @override
  State<CancellationConfirmationDialog> createState() =>
      _CancellationConfirmationDialogState();
}

class _CancellationConfirmationDialogState
    extends State<CancellationConfirmationDialog> {
  bool _closing = false;

  void _close() {
    if (_closing ||
        widget.controller.busy ||
        ModalRoute.of(context)?.isCurrent != true) {
      return;
    }
    _closing = true;
    Navigator.of(context).pop();
  }

  Future<void> _submit() async {
    final model = widget.controller;
    if (_closing ||
        !model.canConfirm ||
        ModalRoute.of(context)?.isCurrent != true) {
      return;
    }
    await model.confirm();
    if (!mounted || model.phase == CancellationPhase.retryable) return;
    _close();
  }

  @override
  Widget build(BuildContext context) {
    final model = widget.controller;
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final reference = model.delivery.reference.trim();
    return ListenableBuilder(
      listenable: model,
      builder: (context, _) {
        final retry = model.phase == CancellationPhase.retryable;
        return PopScope<void>(
          canPop: !model.busy,
          child: Dialog(
            insetPadding: const EdgeInsets.symmetric(
              horizontal: 16,
              vertical: 20,
            ),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 420),
              child: SingleChildScrollView(
                padding: const EdgeInsets.all(22),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Center(
                      child: CircleAvatar(
                        radius: 26,
                        backgroundColor: colors.errorContainer,
                        child: Icon(
                          Icons.priority_high_rounded,
                          size: 30,
                          color: colors.error,
                        ),
                      ),
                    ),
                    const SizedBox(height: 14),
                    Semantics(
                      header: true,
                      namesRoute: true,
                      child: Text(
                        'Cancel this delivery?',
                        textAlign: TextAlign.center,
                        style: theme.textTheme.titleLarge?.copyWith(
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                    const SizedBox(height: 10),
                    Text(
                      reference.isEmpty
                          ? 'This delivery will be cancelled.'
                          : 'Delivery $reference will be cancelled.',
                      textAlign: TextAlign.center,
                    ),
                    const SizedBox(height: 4),
                    const Text(
                      'This action cannot be undone.',
                      textAlign: TextAlign.center,
                    ),
                    const SizedBox(height: 16),
                    Text(
                      'Reason: ${widget.reasonLabel}',
                      textAlign: TextAlign.center,
                      style: theme.textTheme.titleSmall,
                    ),
                    const SizedBox(height: 20),
                    if (retry) ...[
                      Semantics(
                        liveRegion: true,
                        child: Text(
                          'We could not verify the cancellation. Retry the same request or check the current delivery status.',
                          textAlign: TextAlign.center,
                          style: TextStyle(color: colors.error),
                        ),
                      ),
                      const SizedBox(height: 12),
                    ],
                    FilledButton(
                      key: const ValueKey('confirm-cancellation'),
                      onPressed: model.canConfirm ? _submit : null,
                      style: FilledButton.styleFrom(
                        backgroundColor: colors.error,
                        foregroundColor: colors.onError,
                        minimumSize: const Size(0, 50),
                        padding: const EdgeInsets.symmetric(
                          horizontal: 12,
                          vertical: 12,
                        ),
                      ),
                      child: model.busy
                          ? const SizedBox.square(
                              dimension: 22,
                              child: CircularProgressIndicator(
                                strokeWidth: 2,
                                semanticsLabel: 'Cancelling delivery',
                              ),
                            )
                          : Text(
                              retry
                                  ? 'Retry cancellation'
                                  : 'Confirm cancellation',
                              textAlign: TextAlign.center,
                            ),
                    ),
                    const SizedBox(height: 10),
                    OutlinedButton(
                      onPressed: model.busy ? null : _close,
                      style: OutlinedButton.styleFrom(
                        minimumSize: const Size(0, 48),
                      ),
                      child: Text(
                        retry ? 'Check delivery' : 'Keep delivery',
                        textAlign: TextAlign.center,
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        );
      },
    );
  }
}
