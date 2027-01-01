import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/widgets/account_panel.dart';
import '../../data/device_position.dart';
import '../../data/driver_repository.dart';
import '../../domain/driver_route.dart';
import '../../domain/incident.dart';
import '../../domain/mission.dart';
import '../../domain/transfer.dart';
import '../driver_home_controller.dart';
import '../driver_labels.dart';
import '../history_controller.dart';
import '../route_controller.dart';
import '../widgets/driver_dashboard.dart';
import '../widgets/drop_off_view.dart';
import '../widgets/history_detail_view.dart';
import '../widgets/history_view.dart';
import '../widgets/incident_report_view.dart';
import '../widgets/incident_view.dart';
import '../widgets/mission_view.dart';
import '../widgets/pickup_view.dart';
import '../widgets/return_required_view.dart';
import '../widgets/return_view.dart';
import '../widgets/route_view.dart';
import '../widgets/transfer_view.dart';

/// What is opened above a tab. One at a time.
sealed class _Detail {
  const _Detail();
}

class _MissionDetail extends _Detail {
  const _MissionDetail(this.mission);
  final Mission mission;
}

class _StopDetail extends _Detail {
  const _StopDetail(this.stop);
  final RouteStop stop;
}

class _ReturnDetail extends _Detail {
  const _ReturnDetail(this.deliveryId);
  final String deliveryId;
}

class _IncidentDetail extends _Detail {
  const _IncidentDetail(this.incident);
  final Incident incident;
}

class _TransferDetail extends _Detail {
  const _TransferDetail(this.deliveryId, this.role, {this.origin});
  final String deliveryId;
  final TransferRole role;

  /// The incident that led to the transfer, opened again by Back.
  final _Detail? origin;
}

class _HistoryDetail extends _Detail {
  const _HistoryDetail(this.deliveryId);
  final String deliveryId;
}

class _ReportDetail extends _Detail {
  const _ReportDetail(this.deliveryId, this.origin);
  final String? deliveryId;

  /// Opened again when the report is cancelled.
  final _Detail? origin;
}

/// Driver space: Home, Route and History. The avatar opens the account.
class DriverHomeScreen extends StatefulWidget {
  final DriverRepository repository;
  final Widget profileCard;
  final int refreshCount;
  final VoidCallback onRefresh;
  final VoidCallback onSignOut;
  final Future<DevicePosition?> Function() readPosition;

  const DriverHomeScreen({
    super.key,
    required this.repository,
    required this.profileCard,
    required this.refreshCount,
    required this.onRefresh,
    required this.onSignOut,
    this.readPosition = readDevicePosition,
  });

  @override
  State<DriverHomeScreen> createState() => _DriverHomeScreenState();
}

class _DriverHomeScreenState extends State<DriverHomeScreen> {
  /// Until the push notifications of EPIC-06.
  static const _checkInterval = Duration(seconds: 30);

  late final AppLifecycleListener _lifecycle;
  late final Timer _checks;
  late DriverHomeController _home;

  /// Kept with the screen: the last synchronized route survives a tab change.
  late RouteController _route;

  /// The criteria and the list are found again after the details.
  late HistoryController _history;
  int _selectedIndex = 0;

  /// The account and the opened detail stay inside this screen: the bar
  /// remains visible, and signing out also closes them.
  bool _showAccount = false;
  _Detail? _detail;

  bool get _showDetails => _detail != null;

  @override
  void initState() {
    super.initState();
    _startHome();
    // The shift goes on and missions can arrive while the app is closed.
    _lifecycle = AppLifecycleListener(onResume: _refreshHome);
    _checks = Timer.periodic(_checkInterval, (_) {
      final state = WidgetsBinding.instance.lifecycleState;
      if (_selectedIndex == 0 &&
          !_showAccount &&
          !_showDetails &&
          (state == null || state == AppLifecycleState.resumed)) {
        unawaited(_home.check());
        unawaited(_route.check());
      }
    });
  }

  Future<void> _refreshHome() =>
      Future.wait([_home.refresh(), _route.refresh()]);

  void _startHome() {
    _home = DriverHomeController(widget.repository);
    _route = RouteController(widget.repository);
    _history = HistoryController(widget.repository);
    // The route is loaded at once, to be readable if the network is lost.
    unawaited(_refreshHome());
  }

  @override
  void didUpdateWidget(DriverHomeScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.repository != widget.repository) {
      _home.dispose();
      _route.dispose();
      _history.dispose();
      _startHome();
      if (_selectedIndex == 2) unawaited(_history.refresh());
    }
  }

  @override
  void dispose() {
    _checks.cancel();
    _lifecycle.dispose();
    _home.dispose();
    _route.dispose();
    _history.dispose();
    super.dispose();
  }

  /// The Route tab shows the current route, or the one of a mission.
  void _selectTab(int index, {String? route}) {
    if (_selectedIndex == index &&
        !_showAccount &&
        !_showDetails &&
        (index != 1 || _route.reference == route)) {
      return;
    }
    final afterDetail = _showDetails;
    final fromHistory = _detail is _HistoryDetail && _selectedIndex == index;
    setState(() {
      _selectedIndex = index;
      _showAccount = false;
      _detail = null;
    });
    // Back to the list: nothing has changed.
    if (fromHistory) return;
    if (index == 2) unawaited(_history.refresh());
    if (index == 0) {
      unawaited(_home.refresh());
    } else if (afterDetail) {
      // A stop or an incident changes the state of the driver: Home must be right even if the
      // network is lost before it is opened again.
      unawaited(_home.check());
    }
    // Home always shows the current route.
    if (index != 2) unawaited(_route.open(index == 0 ? null : route));
  }

  /// Opens the stop once its mission is acknowledged, otherwise the mission.
  Future<void> _viewStop(RouteStop stop) async {
    // Nothing starts before the update is acknowledged.
    if (_route.update != null) return _selectTab(1);
    final repository = widget.repository;
    final origin = (_selectedIndex, _detail);
    Mission? mission;
    DriverFailure? failure;
    try {
      mission = await repository.mission(stop.deliveryId);
    } on DriverException catch (error) {
      failure = error.failure;
    }
    // The driver may have opened something else in the meantime.
    if (!mounted ||
        repository != widget.repository ||
        origin != (_selectedIndex, _detail) ||
        _showAccount) {
      return;
    }
    if (failure != null) {
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text(driverFailureMessage(failure))));
      return;
    }
    if (mission!.status == MissionStatus.incoming) {
      return mission.awaitsUpdate
          ? _selectTab(1)
          : _open(_TransferDetail(mission.deliveryId, TransferRole.receiver));
    }
    final active =
        mission.status == MissionStatus.acknowledged &&
        (stop.type == StopType.pickup ||
            (stop.type == StopType.parcelReturn) == mission.isReturning);
    if (active) {
      _open(_StopDetail(stop));
    } else {
      _openMission(mission);
    }
  }

  void _open(_Detail? detail) => setState(() => _detail = detail);

  /// A parcel that must go back to its sender has its own view.
  void _openMission(Mission mission) => _open(
    mission.isReturning
        ? _ReturnDetail(mission.deliveryId)
        : _MissionDetail(mission),
  );

  void _report([String? deliveryId]) =>
      _open(_ReportDetail(deliveryId, _detail));

  /// Closes the account first, then the detail. A report returns to its origin.
  void _back() {
    if (_showAccount && _showDetails) {
      return setState(() => _showAccount = false);
    }
    if (_detail
        case _ReportDetail(:final _Detail origin) ||
            _TransferDetail(:final _Detail origin)) {
      return _open(origin);
    }
    _selectTab(_selectedIndex, route: _route.reference);
  }

  Widget _buildBody() {
    if (_showAccount) {
      return AccountPanel(
        profileCard: widget.profileCard,
        roleLabel: 'DRIVER',
        refreshCount: widget.refreshCount,
        onRefresh: widget.onRefresh,
        onSignOut: widget.onSignOut,
      );
    }
    final detail = _detail;
    if (detail != null) return _buildDetail(detail);
    return switch (_selectedIndex) {
      0 => DriverDashboard(
        controller: _home,
        route: _route,
        onRefresh: _refreshHome,
        onOpenMission: (mission) => _open(_MissionDetail(mission)),
        onViewRoute: () => _selectTab(1),
        onViewStop: _viewStop,
        onReport: _report,
        onOpenIncident: (incident) => _open(_IncidentDetail(incident)),
      ),
      1 => RouteView(
        controller: _route,
        onViewStop: _viewStop,
        onReport: _report,
      ),
      _ => HistoryView(
        controller: _history,
        driverName: _driverName,
        onOpen: (entry) => _open(_HistoryDetail(entry.deliveryId!)),
      ),
    };
  }

  Widget _buildDetail(_Detail detail) => switch (detail) {
    _MissionDetail(:final mission) => MissionView(
      key: ValueKey(mission.deliveryId),
      repository: widget.repository,
      mission: mission,
      depotName: _home.driver?.depot.name,
      onViewRoute: () => _selectTab(1, route: mission.routeReference),
      onChanged: (latest) => _detail = _MissionDetail(latest),
      onReport: (mission) => _report(mission.deliveryId),
      onViewReturn: _openMission,
      onViewTransfer: (mission) =>
          _open(_TransferDetail(mission.deliveryId, TransferRole.receiver)),
    ),
    _StopDetail(:final stop) =>
      switch (stop.type) {
        StopType.pickup => PickupView.new,
        StopType.dropOff => DropOffView.new,
        StopType.parcelReturn => ReturnView.new,
      }(
        key: ValueKey((stop.deliveryId, stop.type)),
        repository: widget.repository,
        stop: stop,
        route: _route,
        onClosed: _openMission,
        onViewRoute: () => _selectTab(1, route: _route.reference),
        onViewStop: _viewStop,
        onReport: () => _report(stop.deliveryId),
      ),
    _ReturnDetail(:final deliveryId) => ReturnRequiredView(
      key: ValueKey(deliveryId),
      repository: widget.repository,
      deliveryId: deliveryId,
      route: _route,
      onClosed: (mission) => _open(_MissionDetail(mission)),
      onViewRoute: () => _selectTab(1),
      onViewStop: _viewStop,
    ),
    _ReportDetail(:final deliveryId, :final origin) => IncidentReportView(
      repository: widget.repository,
      deliveryId: deliveryId,
      driverName: _driverName,
      readPosition: widget.readPosition,
      onReported: (incident) => _open(_IncidentDetail(incident)),
      onCancel: () => origin == null ? _back() : _open(origin),
    ),
    _IncidentDetail(:final incident) => IncidentView(
      key: ValueKey(incident.id),
      repository: widget.repository,
      incident: incident,
      onViewRoute: () => _selectTab(1),
      onViewReturn: (deliveryId) => _open(_ReturnDetail(deliveryId)),
      onViewTransfer: (deliveryId) => _open(
        _TransferDetail(deliveryId, TransferRole.sender, origin: detail),
      ),
    ),
    _TransferDetail(:final deliveryId, :final role) => TransferView(
      key: ValueKey((deliveryId, role)),
      repository: widget.repository,
      deliveryId: deliveryId,
      role: role,
      route: _route,
      onViewRoute: () => _selectTab(1),
      onViewStop: _viewStop,
      onReport: () => _report(deliveryId),
    ),
    _HistoryDetail(:final deliveryId) => HistoryDetailView(
      key: ValueKey(deliveryId),
      repository: widget.repository,
      deliveryId: deliveryId,
    ),
  };

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: !_showAccount && !_showDetails,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) _back();
      },
      child: Scaffold(
        appBar: AppBar(
          leading: _showAccount || _showDetails
              ? BackButton(onPressed: _back)
              : null,
          title: const Text('LogiFlow'),
          actions: [
            Padding(
              padding: const EdgeInsets.only(right: 8),
              child: IconButton(
                tooltip: 'Account',
                isSelected: _showAccount,
                onPressed: _showAccount
                    ? _back
                    : () => setState(() => _showAccount = true),
                icon: ListenableBuilder(
                  listenable: _home,
                  builder: (context, _) => _Avatar(initials: _initials),
                ),
              ),
            ),
          ],
        ),
        body: SafeArea(
          child: Align(
            alignment: Alignment.topCenter,
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 720),
              child: _buildBody(),
            ),
          ),
        ),
        bottomNavigationBar: NavigationBar(
          selectedIndex: _selectedIndex,
          onDestinationSelected: _selectTab,
          destinations: const [
            NavigationDestination(icon: Icon(LucideIcons.house), label: 'Home'),
            NavigationDestination(
              icon: Icon(LucideIcons.route),
              label: 'Route',
            ),
            NavigationDestination(
              icon: Icon(LucideIcons.history),
              label: 'History',
            ),
          ],
        ),
      ),
    );
  }

  String? get _driverName => switch (_home.driver) {
    null => null,
    final driver => '${driver.firstName} ${driver.lastName}',
  };

  String? get _initials {
    final driver = _home.driver;
    if (driver == null) return null;
    return [driver.firstName, driver.lastName]
        .map((name) => name.trim())
        .where((name) => name.isNotEmpty)
        .map((name) => name.characters.first.toUpperCase())
        .join();
  }
}

class _Avatar extends StatelessWidget {
  const _Avatar({required this.initials});

  final String? initials;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = initials;
    return CircleAvatar(
      radius: 18,
      backgroundColor: colors.primaryContainer,
      foregroundColor: colors.onPrimaryContainer,
      child: text == null
          ? const Icon(LucideIcons.userRound, size: 20)
          : ExcludeSemantics(
              child: Text(
                text,
                textScaler: TextScaler.noScaling,
                style: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
    );
  }
}
