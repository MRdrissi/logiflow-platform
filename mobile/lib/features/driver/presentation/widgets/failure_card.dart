import 'package:flutter/material.dart';

class FailureCard extends StatelessWidget {
  const FailureCard({
    super.key,
    required this.message,
    required this.onRetry,
    this.canRetry = true,
  });

  final String message;
  final VoidCallback? onRetry;

  /// False for a refusal, which another read would not change.
  final bool canRetry;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      liveRegion: true,
      child: Card.outlined(
        margin: EdgeInsets.zero,
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: 8,
            runSpacing: 8,
            children: [
              Text(
                message,
                style: TextStyle(color: Theme.of(context).colorScheme.error),
              ),
              if (canRetry)
                OutlinedButton(onPressed: onRetry, child: const Text('Retry')),
            ],
          ),
        ),
      ),
    );
  }
}
