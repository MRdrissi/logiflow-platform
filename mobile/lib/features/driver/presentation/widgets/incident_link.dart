import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

/// Opens the report of DRV-06.
class IncidentLink extends StatelessWidget {
  const IncidentLink({super.key, required this.onPressed});

  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return TextButton.icon(
      onPressed: onPressed,
      icon: const Icon(LucideIcons.triangleAlert, size: 20),
      label: const Text('Report an incident'),
    );
  }
}
