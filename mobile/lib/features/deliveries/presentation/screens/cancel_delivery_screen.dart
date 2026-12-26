import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../../domain/delivery.dart';

/// CLI-07-A takes the verified detail. The route never writes on entry or back.
class CancelDeliveryScreen extends StatefulWidget {
  const CancelDeliveryScreen._({required this.delivery});

  final Delivery delivery;

  static Future<bool> open(BuildContext context, Delivery delivery) async {
    if (!delivery.canCancel || ModalRoute.of(context)?.isCurrent != true) {
      return false;
    }
    final result = await Navigator.of(context).push<bool>(
      MaterialPageRoute<bool>(
        builder: (_) => CancelDeliveryScreen._(delivery: delivery),
      ),
    );
    return result ?? false;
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
  CancellationReason? _reason;
  final _comment = TextEditingController();

  @override
  void dispose() {
    _comment.dispose();
    super.dispose();
  }

  void _keepDelivery() {
    if (ModalRoute.of(context)?.isCurrent != true) return;
    Navigator.of(context).pop(false);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final other = _reason == CancellationReason.other;
    final missingComment = other && _comment.text.trim().isEmpty;
    final tooLong = _comment.text.length > 500;
    return Scaffold(
      appBar: AppBar(title: const Text('Cancel delivery')),
      body: SafeArea(
        child: Align(
          alignment: Alignment.topCenter,
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 620),
            child: SingleChildScrollView(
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
                          groupValue: _reason,
                          onChanged: (value) => setState(() => _reason = value),
                          child: Column(
                            children: [
                              for (final reason
                                  in CancellationReason.values) ...[
                                const Divider(
                                  height: 1,
                                  indent: 16,
                                  endIndent: 16,
                                ),
                                RadioListTile<CancellationReason>(
                                  value: reason,
                                  title: Text(cancellationReasonLabel(reason)),
                                  selected: reason == _reason,
                                  controlAffinity:
                                      ListTileControlAffinity.leading,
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
                    onChanged: (_) => setState(() {}),
                    decoration: InputDecoration(
                      border: const OutlineInputBorder(),
                      labelText: other
                          ? 'Additional details (required)'
                          : 'Additional details (optional)',
                      hintText: 'Tell us more…',
                      errorMaxLines: 3,
                      errorText: tooLong
                          ? 'Use at most 500 characters.'
                          : missingComment
                          ? 'Please describe your reason.'
                          : null,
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
                  // SDA-96 will add explicit confirmation and submission here.
                  const Text('No cancellation has been sent.'),
                  OutlinedButton(
                    onPressed: _keepDelivery,
                    style: OutlinedButton.styleFrom(
                      minimumSize: const Size(0, 48),
                    ),
                    child: const Text('Keep delivery'),
                  ),
                ],
              ),
            ),
          ),
        ),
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
                      'Pending',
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
