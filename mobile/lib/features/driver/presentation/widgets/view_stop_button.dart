import 'package:flutter/material.dart';

import '../../domain/driver_route.dart';

/// Opens a stop, once per tap: the stop is first read on the server.
class ViewStopButton extends StatefulWidget {
  const ViewStopButton({
    super.key,
    required this.stop,
    required this.onViewStop,
    this.label = 'View stop',
  });

  final RouteStop stop;
  final Future<void> Function(RouteStop stop) onViewStop;
  final String label;

  @override
  State<ViewStopButton> createState() => _ViewStopButtonState();
}

class _ViewStopButtonState extends State<ViewStopButton> {
  bool _opening = false;

  Future<void> _open() async {
    setState(() => _opening = true);
    await widget.onViewStop(widget.stop);
    if (mounted) setState(() => _opening = false);
  }

  @override
  Widget build(BuildContext context) {
    return FilledButton(
      onPressed: _opening ? null : _open,
      child: Text(widget.label),
    );
  }
}
