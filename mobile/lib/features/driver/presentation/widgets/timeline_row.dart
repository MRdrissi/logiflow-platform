import 'package:flutter/material.dart';

import '../driver_labels.dart';

/// One recorded step, after its time.
class TimelineRow extends StatelessWidget {
  const TimelineRow(this.time, this.text, {super.key});

  final DateTime time;
  final String text;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 12),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SizedBox(
            width: 56,
            child: Text(
              clockLabel(time),
              style: TextStyle(
                color: Theme.of(context).colorScheme.onSurfaceVariant,
              ),
            ),
          ),
          Expanded(child: Text(text)),
        ],
      ),
    );
  }
}
