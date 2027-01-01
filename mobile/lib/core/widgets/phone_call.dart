import 'package:flutter/material.dart';

/// Opens the phone application. Without one, the number is shown instead.
Future<void> callNumber(
  BuildContext context,
  String phoneNumber,
  Future<bool> Function(Uri uri) open,
) async {
  final messenger = ScaffoldMessenger.of(context);
  var opened = false;
  try {
    opened = await open(Uri(scheme: 'tel', path: phoneNumber));
  } on Exception {
    // A device without a phone application. The number stays on screen.
  }
  if (!opened) {
    messenger.showSnackBar(
      SnackBar(content: Text('Could not start the call. Dial $phoneNumber.')),
    );
  }
}
