import 'package:latlong2/latlong.dart';

import '../domain/delivery_draft.dart';

String? requiredText(String? value) =>
    (value ?? '').trim().isEmpty ? 'Required' : null;

double? measurement(String value) {
  final normalized = value.trim().replaceAll(',', '.');

  if (!RegExp(r'^\d+(\.\d+)?$').hasMatch(normalized)) {
    return null;
  }

  final n = double.tryParse(normalized);

  return n != null && n.isFinite && n > 0 ? n : null;
}

bool pickupInPast(DateTime center, DateTime now) =>
    TimeWindow.around(center).startAt.isBefore(now);

class StopInput {
  String name = '';
  String phone = '';
  String street = '';
  String city = '';
  String country = 'MA';
  String postalCode = '';
  String instructions = '';

  LatLng? location;
  DateTime? center;

  // Only called after validating the corresponding Form.
  DeliveryPoint toPoint() {
    final pin = location!;

    return DeliveryPoint(
      contact: Contact(fullName: name.trim(), phoneNumber: phone.trim()),
      address: DeliveryAddress(
        street: street.trim(),
        city: city.trim(),
        countryCode: country.trim().toUpperCase(),
        postalCode: postalCode.trim().isEmpty ? null : postalCode.trim(),
        latitude: pin.latitude,
        longitude: pin.longitude,
      ),
      timeWindow: TimeWindow.around(center!),
      instructions: instructions.trim().isEmpty ? null : instructions.trim(),
    );
  }
}

class ParcelInput {
  ParcelCategory? category;

  String description = '';
  String kg = '';
  String length = '';
  String width = '';
  String height = '';

  bool fragile = false;

  Parcel toParcel() => Parcel(
    category: category!,
    description: description.trim(),
    fragile: fragile,
    weightKg: measurement(kg)!,
    lengthCm: measurement(length)!,
    widthCm: measurement(width)!,
    heightCm: measurement(height)!,
  );
}
