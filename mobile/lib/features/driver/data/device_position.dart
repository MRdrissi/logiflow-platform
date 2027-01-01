import 'package:geolocator/geolocator.dart';

import '../domain/incident.dart';

/// Current position, asked for by the driver. Null when it is refused or not
/// available: a report never depends on it.
Future<DevicePosition?> readDevicePosition() async {
  try {
    var permission = await Geolocator.checkPermission();
    if (permission == LocationPermission.denied) {
      permission = await Geolocator.requestPermission();
    }
    if (permission != LocationPermission.always &&
        permission != LocationPermission.whileInUse) {
      return null;
    }
    final position = await Geolocator.getCurrentPosition(
      locationSettings: const LocationSettings(
        timeLimit: Duration(seconds: 15),
      ),
    );
    return (latitude: position.latitude, longitude: position.longitude);
  } catch (_) {
    // Each platform has its own errors, and all of them mean the same here.
    return null;
  }
}
