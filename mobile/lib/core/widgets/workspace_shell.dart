import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import 'account_panel.dart';

class WorkspaceShell<T extends Object> extends StatefulWidget {
  final String roleLabel;
  final String activityLabel;
  final IconData activityIcon;

  /// Custom views own their scrolling. A shortcut can select the activity
  /// tab with a typed initial value, while the navigation bar passes null.
  final Widget Function(ValueChanged<T> openActivity) homeBuilder;
  final Widget Function(T? initialSelection) activityBuilder;
  final VoidCallback? onReturnHome;

  final Widget profileCard;
  final int refreshCount;
  final VoidCallback onRefresh;
  final VoidCallback onSignOut;

  const WorkspaceShell({
    super.key,
    required this.roleLabel,
    required this.activityLabel,
    required this.activityIcon,
    required this.homeBuilder,
    required this.activityBuilder,
    this.onReturnHome,
    required this.profileCard,
    required this.refreshCount,
    required this.onRefresh,
    required this.onSignOut,
  });

  @override
  State<WorkspaceShell<T>> createState() => _WorkspaceShellState<T>();
}

class _WorkspaceShellState<T extends Object> extends State<WorkspaceShell<T>> {
  int _selectedIndex = 0;

  T? _initialSelection;

  void _selectTab(int index, {T? initialSelection}) {
    if (_selectedIndex == index) return;
    FocusScope.of(context).unfocus();
    setState(() {
      _selectedIndex = index;
      _initialSelection = initialSelection;
    });
    if (index == 0) widget.onReturnHome?.call();
  }

  Widget _buildBody() => switch (_selectedIndex) {
    0 => widget.homeBuilder((value) => _selectTab(1, initialSelection: value)),
    // Keep focus restoration from scrolling back to the search field.
    1 => FocusScope(child: widget.activityBuilder(_initialSelection)),
    _ => AccountPanel(
      profileCard: widget.profileCard,
      roleLabel: widget.roleLabel,
      refreshCount: widget.refreshCount,
      onRefresh: widget.onRefresh,
      onSignOut: widget.onSignOut,
    ),
  };

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('LogiFlow'),
        actions: [
          IconButton(
            onPressed: widget.onSignOut,
            icon: const Icon(LucideIcons.logOut),
            tooltip: 'Sign out',
          ),
        ],
      ),
      body: SafeArea(
        child: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 720),
            child: _buildBody(),
          ),
        ),
      ),
      bottomNavigationBar: NavigationBar(
        selectedIndex: _selectedIndex,
        onDestinationSelected: _selectTab,
        destinations: [
          const NavigationDestination(
            icon: Icon(LucideIcons.house),
            label: 'Home',
          ),
          NavigationDestination(
            icon: Icon(widget.activityIcon),
            label: widget.activityLabel,
          ),
          const NavigationDestination(
            icon: Icon(LucideIcons.userRound),
            label: 'Account',
          ),
        ],
      ),
    );
  }
}
