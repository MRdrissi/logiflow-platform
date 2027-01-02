import 'package:geolocator/geolocator.dart';

typedef DevicePosition = ({double latitude, double longitude});

/// Current position of the phone. Null when it is refused or not available.
/// Not used by a report: the system knows the last recorded position.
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
