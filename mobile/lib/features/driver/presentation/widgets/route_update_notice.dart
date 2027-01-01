import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../driver_labels.dart';
import '../route_controller.dart';
import 'notice_card.dart';

/// When and why the route has changed, on Home and on Route.
class RouteUpdateNotice extends StatelessWidget {
  const RouteUpdateNotice(this.update, {super.key});

  final RouteUpdate update;

  @override
  Widget build(BuildContext context) {
    return NoticeCard(
      icon: LucideIcons.refreshCw,
      title: 'Route updated ${momentLabel(update.at)}',
      detail: update.missions.length == 1
          ? 'New handoff after a breakdown.'
          : '${update.missions.length} new handoffs after a breakdown.',
      color: AppTheme.warning,
      background: AppTheme.warningContainer,
    );
  }
}
