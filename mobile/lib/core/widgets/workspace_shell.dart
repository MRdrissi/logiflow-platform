import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

class WorkspaceShell<T extends Object> extends StatefulWidget {
  final String title;
  final String description;
  final String roleLabel;
  final String activityLabel;
  final String activityTitle;
  final String activityDescription;
  final IconData activityIcon;
  final Widget? homeAction;

  /// Custom views own their scrolling. A shortcut can select the activity
  /// tab with a typed initial value, while the navigation bar passes null.
  final Widget Function(ValueChanged<T> openActivity)? homeBuilder;
  final Widget Function(T? initialSelection)? activityBuilder;
  final VoidCallback? onReturnHome;

  /// Mounted only on the activity tab. Provides its own scrolling.
  final Widget? activityBody;
  final Widget profileCard;
  final int refreshCount;
  final VoidCallback onRefresh;
  final VoidCallback onSignOut;

  const WorkspaceShell({
    super.key,
    required this.title,
    required this.description,
    required this.roleLabel,
    required this.activityLabel,
    required this.activityTitle,
    required this.activityDescription,
    required this.activityIcon,
    this.homeAction,
    this.homeBuilder,
    this.activityBuilder,
    this.onReturnHome,
    this.activityBody,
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

  Widget _buildHome(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(widget.title, style: Theme.of(context).textTheme.headlineMedium),
        const SizedBox(height: 8),
        Text(widget.description),

        if (widget.homeAction != null) ...[
          const SizedBox(height: 16),
          widget.homeAction!,
        ],

        const SizedBox(height: 32),
        Card(
          child: Padding(
            padding: const EdgeInsets.all(24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Icon(
                  widget.activityIcon,
                  size: 40,
                  color: Theme.of(context).colorScheme.primary,
                ),
                const SizedBox(height: 16),
                Text(
                  widget.activityTitle,
                  style: Theme.of(context).textTheme.titleLarge,
                ),
                const SizedBox(height: 8),
                Text(widget.activityDescription),
                const SizedBox(height: 24),
                SizedBox(
                  width: double.infinity,
                  child: FilledButton(
                    onPressed: () => _selectTab(1),
                    child: Text('Open ${widget.activityLabel.toLowerCase()}'),
                  ),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }

  Widget _buildActivity(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(
          widget.activityTitle,
          style: Theme.of(context).textTheme.headlineMedium,
        ),
        const SizedBox(height: 48),
        Icon(
          widget.activityIcon,
          size: 64,
          color: Theme.of(context).colorScheme.primary,
        ),
        const SizedBox(height: 16),
        const Text(
          'Delivery services are not connected yet.',
          textAlign: TextAlign.center,
        ),
      ],
    );
  }

  Widget _buildAccount(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text('Your account', style: Theme.of(context).textTheme.headlineMedium),
        const SizedBox(height: 24),
        widget.profileCard,
        const SizedBox(height: 16),
        Card(
          child: Column(
            children: [
              ListTile(
                leading: const Icon(LucideIcons.userRound),
                title: const Text('Role'),
                subtitle: Text(widget.roleLabel),
              ),
              const Divider(height: 1),
              const ListTile(
                leading: Icon(LucideIcons.shieldCheck),
                title: Text('Session active'),
              ),
              const Divider(height: 1),
              ListTile(
                leading: const Icon(LucideIcons.refreshCw),
                title: const Text('Token renewals'),
                trailing: Text('${widget.refreshCount}'),
              ),
            ],
          ),
        ),
        const SizedBox(height: 24),
        OutlinedButton.icon(
          onPressed: widget.onRefresh,
          icon: const Icon(LucideIcons.refreshCw),
          label: const Text('Refresh session'),
        ),
        const SizedBox(height: 12),
        FilledButton.icon(
          onPressed: widget.onSignOut,
          icon: const Icon(LucideIcons.logOut),
          label: const Text('Sign out'),
        ),
      ],
    );
  }

  Widget _buildBody(BuildContext context) {
    final home = widget.homeBuilder;
    if (_selectedIndex == 0 && home != null) {
      return home((value) => _selectTab(1, initialSelection: value));
    }
    if (_selectedIndex == 1) {
      final activity =
          widget.activityBuilder?.call(_initialSelection) ??
          widget.activityBody;
      // Keep focus restoration from scrolling back to the search field.
      if (activity != null) return FocusScope(child: activity);
    }
    return SingleChildScrollView(
      padding: const EdgeInsets.all(24),
      child: switch (_selectedIndex) {
        0 => _buildHome(context),
        1 => _buildActivity(context),
        _ => _buildAccount(context),
      },
    );
  }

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
            child: _buildBody(context),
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
