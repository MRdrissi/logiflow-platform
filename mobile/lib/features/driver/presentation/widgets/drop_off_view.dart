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

/// DRV-05, views A (departure), B (code of the recipient, then handover) and C
/// (delivered). The code alone does not close the delivery.
class DropOffView extends StopView {
  const DropOffView({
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
  State<DropOffView> createState() => _DropOffViewState();
}

class _DropOffViewState extends StopViewState<DropOffView, DropOff> {
  @override
  late final DropOffController controller = DropOffController(
    widget.repository,
    widget.stop.deliveryId,
  );

  @override
  String get person => 'recipient';
  @override
  bool get showsCode => controller.arrived && !controller.verified;
  @override
  String get title => controller.done
      ? 'Delivery complete'
      : controller.verified
      ? 'Hand over the parcel'
      : controller.arrived
      ? 'Verify recipient'
      : 'Drop-off details';

  @override
  List<Widget> content(Mission mission, DropOff details) {
    if (controller.done) return _delivered(details);
    if (controller.verified) return _handover(details);
    if (!controller.arrived) {
      return departureStep(mission, details, details.status);
    }
    return codeStep(
      details,
      hint: 'Verify before handing over the parcel.',
      label: 'Verify code',
      busyLabel: 'Verifying code...',
    );
  }

  List<Widget> _handover(DropOff dropOff) {
    final command = controller.command;
    final parcel = dropOff.parcel;
    return [
      NoticeCard(
        icon: LucideIcons.userCheck,
        title: 'Recipient verified ${momentLabel(dropOff.verifiedAt!)}',
        detail: 'Hand over the parcel, then confirm the delivery.',
        color: AppTheme.success,
        background: AppTheme.successContainer,
      ),
      const SizedBox(height: 12),
      StopPanel(
        title: 'Parcel to hand over',
        children: [
          if (dropOff.contact != null)
            DetailRow('Recipient', dropOff.contact!.fullName),
          DetailRow('Content', parcel.description),
          DetailRow('Weight', '${numberLabel(parcel.weightKg)} kg'),
          DetailRow('Handling', parcel.fragile ? 'Fragile' : 'Standard'),
        ],
      ),
      const SizedBox(height: 20),
      const StopHint('Do not confirm if the recipient does not take it.'),
      FilledButton(
        onPressed: command == null ? controller.handOver : null,
        child: Text(
          command == StopCommand.handOver
              ? 'Confirming delivery...'
              : 'Confirm delivery',
        ),
      ),
    ];
  }

  List<Widget> _delivered(DropOff dropOff) => [
    NoticeCard(
      icon: LucideIcons.packageCheck,
      title: 'Delivery confirmed',
      detail: 'Recipient code verified ${momentLabel(dropOff.verifiedAt!)}.',
      color: AppTheme.success,
      background: AppTheme.successContainer,
    ),
    const SizedBox(height: 12),
    StopPanel(
      title: '#${widget.stop.deliveryReference}',
      children: [
        DetailRow('Status', dropOff.status.label),
        DetailRow('Handed over', clockLabel(dropOff.deliveredAt!)),
      ],
    ),
    const SizedBox(height: 12),
    ...progressStep(),
  ];
}
