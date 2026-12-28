import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../../data/delivery_repository.dart';
import '../../domain/delivery.dart';
import '../delivery_cancellation_controller.dart';
import '../widgets/cancellation_confirmation_dialog.dart';

/// A null route result means no change. A non-null result requests a refresh.
/// Only a verified cancellation carries a delivery for the success screen.
class CancellationResult {
  const CancellationResult({this.cancelled});

  final Delivery? cancelled;
}

/// CLI-07-A takes the verified detail. The route never writes on entry or back.
class CancelDeliveryScreen extends StatefulWidget {
  const CancelDeliveryScreen._({
    required this.delivery,
    required this.deliveries,
  });

  final Delivery delivery;
  final DeliveryRepository deliveries;

  static Future<CancellationResult?> open(
    BuildContext context,
    Delivery delivery, {
    required DeliveryRepository deliveries,
  }) async {
    if (!delivery.canCancel || ModalRoute.of(context)?.isCurrent != true) {
      return null;
    }
    return Navigator.of(context).push<CancellationResult>(
      MaterialPageRoute<CancellationResult>(
        builder: (_) =>
            CancelDeliveryScreen._(delivery: delivery, deliveries: deliveries),
      ),
    );
  }

  @override
  State<CancelDeliveryScreen> createState() => _CancelDeliveryScreenState();
}

String cancellationReasonLabel(CancellationReason reason) => switch (reason) {
  CancellationReason.noLongerNeeded => 'I no longer need this delivery',
  CancellationReason.incorrectInformation => 'Incorrect delivery information',
  CancellationReason.changeOfPlans => 'Change of plans',
  CancellationReason.timingNoLongerWorks => 'Delivery timing no longer works',
  CancellationReason.other => 'Other',
};

class _CancelDeliveryScreenState extends State<CancelDeliveryScreen> {
  final _comment = TextEditingController();
  final _formKey = GlobalKey();
  late final DeliveryCancellationController _model;
  bool _closing = false;

  @override
  void initState() {
    super.initState();
    _model = DeliveryCancellationController(widget.deliveries, widget.delivery);
  }

  @override
  void dispose() {
    _model.dispose();
    _comment.dispose();
    super.dispose();
  }

  void _finish({required bool refresh, String? message}) {
    if (_closing || ModalRoute.of(context)?.isCurrent != true) return;
    _closing = true;
    if (message != null) {
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text(message)));
    }
    Navigator.of(context).pop<CancellationResult>(
      refresh ? CancellationResult(cancelled: _model.cancelled) : null,
    );
  }

  Future<void> _review() async {
    if (_closing ||
        ModalRoute.of(context)?.isCurrent != true ||
        !_model.beginReview()) {
      return;
    }
    FocusScope.of(context).unfocus();
    await CancellationConfirmationDialog.show(
      context,
      controller: _model,
      reasonLabel: cancellationReasonLabel(_model.reason!),
    );
    if (!mounted || _closing) return;

    switch (_model.phase) {
      case CancellationPhase.reviewing:
        _model.keepEditing();
      case CancellationPhase.editing:
        // Validation failed. The same draft remains editable.
        return;
      case CancellationPhase.completed:
        _finish(refresh: true);
      case CancellationPhase.refreshRequired:
        final message = switch (_model.error?.failure) {
          DeliveryFailure.versionConflict =>
            'This delivery has changed. Reloading its current status.',
          DeliveryFailure.unauthorized => 'Please sign in again.',
          DeliveryFailure.forbidden ||
          DeliveryFailure.notFound => 'This delivery is no longer available.',
          _ =>
            'Cancellation could not be verified. Reloading delivery details.',
        };
        _finish(refresh: true, message: message);
      case CancellationPhase.retryable:
        // Back or Check delivery after a lost response must reconcile the read.
        _finish(refresh: true, message: 'Checking the latest delivery status.');
      case CancellationPhase.submitting:
        return;
    }
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: _model,
      builder: (context, _) => Scaffold(
        appBar: AppBar(title: const Text('Cancel delivery')),
        body: SafeArea(
          child: Align(
            alignment: Alignment.topCenter,
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 620),
              child: LayoutBuilder(
                builder: (context, constraints) {
                  final inline =
                      constraints.maxHeight < 350 ||
                      MediaQuery.textScalerOf(context).scale(14) > 24;
                  final actions = _actions(context);
                  final form = _form(context, inline ? actions : null);
                  if (inline) return form;
                  return Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Expanded(child: form),
                      const Divider(height: 1),
                      Padding(
                        padding: const EdgeInsets.all(16),
                        child: actions,
                      ),
                    ],
                  );
                },
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _actions(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      mainAxisSize: MainAxisSize.min,
      spacing: 8,
      children: [
        if (_model.error?.failure == DeliveryFailure.validation)
          Semantics(
            liveRegion: true,
            child: Text(
              'Check the reason and details before continuing.',
              style: TextStyle(color: colors.error),
            ),
          ),
        FilledButton(
          key: const ValueKey('cancellation-continue'),
          onPressed: _model.canContinue ? _review : null,
          style: FilledButton.styleFrom(
            backgroundColor: colors.error,
            foregroundColor: colors.onError,
          ),
          child: const Text('Continue'),
        ),
        OutlinedButton(
          onPressed: _model.canEdit ? () => _finish(refresh: false) : null,
          style: OutlinedButton.styleFrom(minimumSize: const Size(0, 48)),
          child: const Text('Keep delivery'),
        ),
      ],
    );
  }

  Widget _form(BuildContext context, Widget? inlineActions) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final other = _model.reason == CancellationReason.other;
    return SingleChildScrollView(
      key: _formKey,
      padding: const EdgeInsets.all(16),
      keyboardDismissBehavior: ScrollViewKeyboardDismissBehavior.onDrag,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: 16,
        children: [
          _OrderSummary(delivery: widget.delivery),
          Card.outlined(
            margin: EdgeInsets.zero,
            color: colors.surface,
            clipBehavior: Clip.antiAlias,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Padding(
                  padding: const EdgeInsets.fromLTRB(16, 16, 16, 4),
                  child: Text(
                    'Why are you cancelling?',
                    style: theme.textTheme.titleMedium,
                  ),
                ),
                const Padding(
                  padding: EdgeInsets.fromLTRB(16, 0, 16, 12),
                  child: Text('Select one reason.'),
                ),
                RadioGroup<CancellationReason>(
                  groupValue: _model.reason,
                  onChanged: _model.selectReason,
                  child: Column(
                    children: [
                      for (final reason in CancellationReason.values) ...[
                        const Divider(height: 1, indent: 16, endIndent: 16),
                        RadioListTile<CancellationReason>(
                          value: reason,
                          title: Text(cancellationReasonLabel(reason)),
                          selected: reason == _model.reason,
                          controlAffinity: ListTileControlAffinity.leading,
                        ),
                      ],
                    ],
                  ),
                ),
              ],
            ),
          ),
          TextField(
            key: const ValueKey('cancellation-comment'),
            controller: _comment,
            minLines: 2,
            maxLines: 5,
            maxLength: 500,
            maxLengthEnforcement: MaxLengthEnforcement.enforced,
            onChanged: _model.setComment,
            decoration: InputDecoration(
              border: const OutlineInputBorder(),
              labelText: other
                  ? 'Additional details (required)'
                  : 'Additional details (optional)',
              hintText: 'Tell us more…',
              errorMaxLines: 3,
              errorText: _model.commentError,
            ),
          ),
          DecoratedBox(
            decoration: BoxDecoration(
              color: colors.errorContainer,
              borderRadius: BorderRadius.circular(12),
            ),
            child: Padding(
              padding: const EdgeInsets.all(14),
              child: Text(
                'Cancellation is final. You will need to create a new delivery if you change your mind.',
                style: theme.textTheme.bodyMedium?.copyWith(
                  color: colors.onErrorContainer,
                ),
              ),
            ),
          ),
          ?inlineActions,
        ],
      ),
    );
  }
}

class _OrderSummary extends StatelessWidget {
  const _OrderSummary({required this.delivery});

  final Delivery delivery;

  String _stop(RecordedPoint? point) {
    final address = point?.address;
    if (address == null) return 'Not available';
    final parts = [
      address.city,
      address.street,
    ].map((part) => part.trim()).where((part) => part.isNotEmpty);
    return parts.isEmpty ? 'Not available' : parts.join(', ');
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final cents = delivery.price?.centimes;
    final price = cents == null
        ? 'Not available'
        : '${cents ~/ 100}.${(cents % 100).toString().padLeft(2, '0')} MAD';
    final reference = delivery.reference.trim();
    return Card.outlined(
      margin: EdgeInsets.zero,
      color: colors.surface,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          spacing: 8,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: 8,
              runSpacing: 6,
              children: [
                const Text('Delivery reference'),
                DecoratedBox(
                  decoration: BoxDecoration(
                    color: colors.primaryContainer,
                    borderRadius: BorderRadius.circular(16),
                  ),
                  child: Padding(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 10,
                      vertical: 4,
                    ),
                    child: Text(
                      delivery.status.label,
                      style: TextStyle(color: colors.onPrimaryContainer),
                    ),
                  ),
                ),
              ],
            ),
            Text(
              reference.isEmpty ? 'Not available' : reference,
              style: theme.textTheme.titleLarge?.copyWith(
                fontWeight: FontWeight.bold,
                color: colors.primary,
              ),
            ),
            Text('${_stop(delivery.pickup)} → ${_stop(delivery.destination)}'),
            const Divider(height: 8),
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: 10,
              children: [
                const Text('Delivery price'),
                Text(
                  price,
                  style: theme.textTheme.titleMedium?.copyWith(
                    color: colors.primary,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
