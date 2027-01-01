import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../driver_labels.dart';
import 'notice_card.dart';

/// The driver must know that the route can have changed since.
class SyncNotice extends StatelessWidget {
  const SyncNotice({
    super.key,
    required this.offline,
    required this.syncedAt,
    required this.onRetry,
  });

  final bool offline;
  final DateTime syncedAt;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    return NoticeCard(
      icon: LucideIcons.wifiOff,
      title: offline ? "You're offline" : 'Could not refresh',
      detail: 'Last updated ${momentLabel(syncedAt)}. Read only.',
      color: AppTheme.warning,
      background: AppTheme.warningContainer,
      action: TextButton(onPressed: onRetry, child: const Text('Retry')),
    );
  }
}
