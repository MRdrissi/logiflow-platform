import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

/// DRV-06. SDA-212 brings the report and activates this link.
class IncidentLink extends StatelessWidget {
  const IncidentLink({super.key});

  @override
  Widget build(BuildContext context) {
    return TextButton.icon(
      onPressed: null,
      icon: const Icon(LucideIcons.triangleAlert, size: 20),
      label: const Text('Report an incident (coming soon)'),
    );
  }
}
