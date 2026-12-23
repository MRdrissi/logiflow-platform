import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../../core/network/api_client.dart';
import '../data/profile_service.dart';

/// Displays the identity confirmed by the backend.
class ProfileCard extends StatefulWidget {
  final Future<UserProfile> Function() loadProfile;

  const ProfileCard({super.key, required this.loadProfile});

  @override
  State<ProfileCard> createState() => _ProfileCardState();
}

class _ProfileCardState extends State<ProfileCard> {
  late Future<UserProfile> _profile;

  @override
  void initState() {
    super.initState();

    _profile = widget.loadProfile();
  }

  void _retry() {
    setState(() {
      _profile = widget.loadProfile();
    });
  }

  @override
  Widget build(BuildContext context) {
    return Card(
      child: FutureBuilder<UserProfile>(
        future: _profile,
        builder: (context, snapshot) {
          if (snapshot.connectionState != ConnectionState.done) {
            return const ListTile(
              leading: SizedBox.square(
                dimension: 24,
                child: CircularProgressIndicator(strokeWidth: 2),
              ),
              title: Text('Loading your profile...'),
            );
          }

          final profile = snapshot.data;

          return profile == null
              ? _buildError(context, snapshot.error)
              : _buildProfile(profile);
        },
      ),
    );
  }

  Widget _buildProfile(UserProfile profile) {
    return Column(
      children: [
        ListTile(
          leading: const Icon(LucideIcons.userRound),
          title: const Text('Username'),
          subtitle: Text(profile.username),
        ),
        const Divider(height: 1),
        ListTile(
          leading: const Icon(LucideIcons.badgeCheck),
          title: const Text('Identity verified'),
          subtitle: Text(
            profile.roles.isEmpty
                ? 'No business role'
                : 'Verified roles: ${profile.roles.join(', ')}',
          ),
        ),
      ],
    );
  }

  Widget _buildError(BuildContext context, Object? error) {
    final message = error is ApiException
        ? error.message
        : const ApiException(ApiFailure.unavailable).message;

    return Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Icon(
            LucideIcons.circleAlert,
            size: 40,
            color: Theme.of(context).colorScheme.error,
          ),
          const SizedBox(height: 16),
          Text(
            'Unable to load your profile',
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.titleMedium,
          ),
          const SizedBox(height: 8),
          Text(message, textAlign: TextAlign.center),
          const SizedBox(height: 16),
          OutlinedButton.icon(
            onPressed: _retry,
            icon: const Icon(LucideIcons.refreshCw),
            label: const Text('Try again'),
          ),
        ],
      ),
    );
  }
}
