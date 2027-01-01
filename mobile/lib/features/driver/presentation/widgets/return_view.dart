import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../domain/mission.dart';
import '../../domain/stop_details.dart';
import '../driver_labels.dart';
import '../stop_controller.dart';
import 'detail_row.dart';
import 'notice_card.dart';
import 'stop_view.dart';

/// Return stop of DRV-06: the departure, the code of the sender and the end.
/// Without the code, the delivery stays open and the parcel stays on board.
class ReturnView extends StopView {
  const ReturnView({
    super.key,
    required super.repository,
    required super.stop,
    required super.route,
    required super.onClosed,
    required super.onViewRoute,
    required super.onViewStop,
    required super.onReport,
    super.open,
  });

  @override
  State<ReturnView> createState() => _ReturnViewState();
}

class _ReturnViewState extends StopViewState<ReturnView, ParcelReturn> {
  @override
  late final ReturnController controller = ReturnController(
    widget.repository,
    widget.stop.deliveryId,
  );

  @override
  String get name => 'Return';
  @override
  String get arrivalLabel => 'Arrived at sender';
  @override
  String get person => 'sender';
  @override
  bool get showsCode => controller.arrived && !controller.done;
  @override
  String get title => controller.done
      ? 'Return complete'
      : controller.arrived
      ? 'Return the parcel'
      : 'Return details';

  @override
  List<Widget> content(Mission mission, ParcelReturn details) {
    if (controller.done) return _returned(details);
    if (!controller.arrived) {
      return departureStep(mission, details, details.status);
    }
    return codeStep(
      details,
      hint: 'Confirm only once the sender has the parcel.',
      label: 'Confirm return',
      busyLabel: 'Confirming return...',
    );
  }

  List<Widget> _returned(ParcelReturn details) => [
    NoticeCard(
      icon: LucideIcons.packageCheck,
      title: 'Parcel returned ${momentLabel(details.returnedAt!)}',
      detail: 'The sender has the parcel. The system closed the delivery.',
      color: AppTheme.success,
      background: AppTheme.successContainer,
    ),
    const SizedBox(height: 12),
    StopPanel(
      title: '#${widget.stop.deliveryReference}',
      children: [DetailRow('Status', details.status.label)],
    ),
    const SizedBox(height: 12),
    ...progressStep(),
  ];
}
