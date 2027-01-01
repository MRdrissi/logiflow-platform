import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/theme/app_theme.dart';
import '../../../deliveries/domain/delivery.dart';
import '../../domain/mission.dart';
import '../../domain/stop_details.dart';
import '../driver_labels.dart';
import '../stop_controller.dart';
import 'detail_row.dart';
import 'notice_card.dart';
import 'stop_view.dart';

/// DRV-04, views A (departure), B (parcel check) and C (code of the sender).
/// The server gives the current step, apart from the check of the parcel.
class PickupView extends StopView {
  const PickupView({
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
  State<PickupView> createState() => _PickupViewState();
}

class _PickupViewState extends StopViewState<PickupView, Pickup> {
  @override
  late final controller = PickupController(
    widget.repository,
    widget.stop.deliveryId,
  );
  bool _parcelMatches = false;
  bool _checked = false;

  @override
  String get person => 'sender';
  @override
  bool get showsCode => _checked;
  @override
  String get title => controller.done
      ? 'Pickup complete'
      : !controller.arrived
      ? 'Pickup details'
      : _checked
      ? 'Confirm pickup'
      : 'Check pickup';

  @override
  List<Widget> content(Mission mission, Pickup details) {
    if (controller.done) return _collected(details);
    if (!controller.arrived) {
      return departureStep(
        mission,
        details,
        // The delivery service can answer before the mission is updated.
        controller.departed ? DeliveryStatus.pickingUp : details.status,
      );
    }
    if (!_checked) return _check(details);
    return codeStep(
      details,
      hint: 'Confirm pickup only with the parcel in hand.',
      label: 'Confirm pickup',
      busyLabel: 'Confirming pickup...',
    );
  }

  // View B.
  List<Widget> _check(Pickup pickup) {
    final parcel = pickup.parcel;
    return [
      NoticeCard(
        icon: LucideIcons.mapPinCheck,
        title: 'Arrived ${momentLabel(pickup.arrivedAt!)}',
        detail: 'A code was sent to the sender.',
        color: AppTheme.success,
        background: AppTheme.successContainer,
      ),
      const SizedBox(height: 12),
      StopPanel(
        title: 'Check the parcel',
        children: [
          DetailRow('Category', categoryLabel(parcel.category)),
          DetailRow('Content', parcel.description),
          DetailRow('Weight', '${numberLabel(parcel.weightKg)} kg'),
          DetailRow('Dimensions', dimensionsLabel(parcel)),
          DetailRow('Handling', parcel.fragile ? 'Fragile' : 'Standard'),
        ],
      ),
      const SizedBox(height: 12),
      CheckboxListTile(
        value: _parcelMatches,
        onChanged: (value) => setState(() => _parcelMatches = value == true),
        controlAffinity: ListTileControlAffinity.leading,
        contentPadding: EdgeInsets.zero,
        title: const Text('Parcel matches the details'),
      ),
      const SizedBox(height: 8),
      FilledButton(
        onPressed: _parcelMatches
            ? () => setState(() => _checked = true)
            : null,
        child: const Text('Continue to code'),
      ),
    ];
  }

  List<Widget> _collected(Pickup pickup) => [
    NoticeCard(
      icon: LucideIcons.packageCheck,
      title: 'Collected ${momentLabel(pickup.collectedAt!)}',
      detail: 'The parcel is on board. The delivery is in transit.',
      color: AppTheme.success,
      background: AppTheme.successContainer,
    ),
    const SizedBox(height: 12),
    ...progressStep(),
  ];
}
