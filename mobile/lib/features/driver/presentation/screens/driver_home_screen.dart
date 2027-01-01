import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../../core/widgets/account_panel.dart';
import '../../data/driver_repository.dart';
import '../../domain/driver_route.dart';
import '../../domain/mission.dart';
import '../driver_home_controller.dart';
import '../driver_labels.dart';
import '../route_controller.dart';
import '../widgets/driver_dashboard.dart';
import '../widgets/drop_off_view.dart';
import '../widgets/mission_view.dart';
import '../widgets/pickup_view.dart';
import '../widgets/route_view.dart';

/// Driver space: Home, Route and History. The avatar opens the account.
class DriverHomeScreen extends StatefulWidget {
  final DriverRepository repository;
  final Widget profileCard;
  final int refreshCount;
  final VoidCallback onRefresh;
  final VoidCallback onSignOut;

  const DriverHomeScreen({
    super.key,
    required this.repository,
    required this.profileCard,
    required this.refreshCount,
    required this.onRefresh,
    required this.onSignOut,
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
  int _selectedIndex = 0;

  /// The account and the opened mission stay inside this screen: the bar
  /// remains visible, and signing out also closes them.
  bool _showAccount = false;
  Mission? _mission;
  RouteStop? _stop;

  bool get _showDetails => _mission != null || _stop != null;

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
    // The route is loaded at once, to be readable if the network is lost.
    unawaited(_refreshHome());
  }

  @override
  void didUpdateWidget(DriverHomeScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.repository != widget.repository) {
      _home.dispose();
      _route.dispose();
      _startHome();
    }
  }

  @override
  void dispose() {
    _checks.cancel();
    _lifecycle.dispose();
    _home.dispose();
    _route.dispose();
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
    final afterStop = _stop != null;
    setState(() {
      _selectedIndex = index;
      _showAccount = false;
      _mission = null;
      _stop = null;
    });
    if (index == 0) {
      unawaited(_home.refresh());
    } else if (afterStop) {
      // A stop changes the state of the driver: Home must be right even if the
      // network is lost before it is opened again.
      unawaited(_home.check());
    }
    // Home always shows the current route.
    if (index != 2) unawaited(_route.open(index == 0 ? null : route));
  }

  /// Opens DRV-04 or DRV-05 once the mission is acknowledged. Until SDA-212, a
  /// return opens the details of its mission.
  Future<void> _viewStop(RouteStop stop) async {
    final repository = widget.repository;
    final origin = (_selectedIndex, _mission, _stop);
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
        origin != (_selectedIndex, _mission, _stop) ||
        _showAccount) {
      return;
    }
    if (failure != null) {
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text(driverFailureMessage(failure))));
      return;
    }
    final active =
        mission!.status == MissionStatus.acknowledged &&
        (stop.type == StopType.pickup ||
            stop.type == StopType.dropOff && mission.returnRequiredAt == null);
    setState(() {
      _stop = active ? stop : null;
      _mission = active ? null : mission;
    });
  }

  /// Closes the account first, then the mission or the stop.
  void _back() {
    if (!_showAccount || !_showDetails) {
      return _selectTab(_selectedIndex, route: _route.reference);
    }
    setState(() => _showAccount = false);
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
    final mission = _mission;
    if (mission != null) {
      return MissionView(
        key: ValueKey(mission.deliveryId),
        repository: widget.repository,
        mission: mission,
        depotName: _home.driver?.depot.name,
        onViewRoute: () => _selectTab(1, route: mission.routeReference),
        onChanged: (latest) => _mission = latest,
      );
    }
    final stop = _stop;
    if (stop != null) {
      final open = stop.type == StopType.pickup
          ? PickupView.new
          : DropOffView.new;
      return open(
        key: ValueKey((stop.deliveryId, stop.type)),
        repository: widget.repository,
        stop: stop,
        route: _route,
        onClosed: (mission) => setState(() {
          _stop = null;
          _mission = mission;
        }),
        onViewRoute: () => _selectTab(1, route: _route.reference),
        onViewStop: _viewStop,
      );
    }
    return switch (_selectedIndex) {
      0 => DriverDashboard(
        controller: _home,
        route: _route,
        onRefresh: _refreshHome,
        onOpenMission: (mission) => setState(() => _mission = mission),
        onViewRoute: () => _selectTab(1),
        onViewStop: _viewStop,
      ),
      1 => RouteView(controller: _route, onViewStop: _viewStop),
      // DRV-08 belongs to US-04-07.
      _ => const _ComingSoon(
        title: 'History',
        icon: LucideIcons.history,
        message: 'Your history is not available in the application yet.',
      ),
    };
  }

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

class _ComingSoon extends StatelessWidget {
  const _ComingSoon({
    required this.title,
    required this.icon,
    required this.message,
  });

  final String title;
  final IconData icon;
  final String message;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return SingleChildScrollView(
      padding: const EdgeInsets.all(24),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(title, style: theme.textTheme.headlineMedium),
          const SizedBox(height: 48),
          Icon(icon, size: 64, color: theme.colorScheme.primary),
          const SizedBox(height: 16),
          Text(message, textAlign: TextAlign.center),
        ],
      ),
    );
  }
}
