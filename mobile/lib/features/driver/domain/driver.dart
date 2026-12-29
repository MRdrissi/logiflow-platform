import '../../deliveries/domain/delivery.dart';
import '../../deliveries/domain/delivery_draft.dart';

enum DriverAvailability { offline, available, busy }

enum DriverAccountStatus { pending, sent, active, suspended }

class Depot {
  final String code;
  final String name;
  final String city;

  Depot.fromJson(Json json)
    : code = json['code'] as String,
      name = json['name'] as String,
      city = json['city'] as String;
}

class DriverVehicle {
  final String brand;
  final String model;
  final String registrationNumber;
  final double maxWeightKg;
  final double maxVolumeM3;

  DriverVehicle.fromJson(Json json)
    : brand = json['brand'] as String,
      model = json['model'] as String,
      registrationNumber = json['registrationNumber'] as String,
      maxWeightKg = (json['maxWeightKg'] as num).toDouble(),
      maxVolumeM3 = (json['maxVolumeM3'] as num).toDouble();
}

/// Own profile of the signed-in driver.
/// The server does not fill `activity` and `load` here: read them on the route.
class Driver {
  final String id;
  final String firstName;
  final String lastName;
  final String email;
  final String phoneNumber;
  final Depot depot;
  final DriverVehicle vehicle;
  final DriverAccountStatus accountStatus;
  final DriverAvailability availability;
  final DateTime? shiftStartedAt;
  final int version;

  bool get onShift => availability != DriverAvailability.offline;

  Driver.fromJson(Json json)
    : id = requireId(json['id'] as String),
      firstName = json['firstName'] as String,
      lastName = json['lastName'] as String,
      email = json['email'] as String,
      phoneNumber = json['phoneNumber'] as String,
      depot = Depot.fromJson(json['depot'] as Json),
      vehicle = DriverVehicle.fromJson(json['vehicle'] as Json),
      accountStatus = DriverAccountStatus.values.byName(
        (json['accountStatus'] as String).toLowerCase(),
      ),
      availability = DriverAvailability.values.byName(
        (json['availability'] as String).toLowerCase(),
      ),
      shiftStartedAt = parseOptionalInstant(json['shiftStartedAt']),
      version = json['version'] as int {
    if (onShift != (shiftStartedAt != null)) {
      throw const FormatException('Inconsistent shift');
    }
  }
}

DateTime? parseOptionalInstant(Object? value) =>
    value == null ? null : parseInstant(value as String);

/// A local day in Africa/Casablanca, held at midnight UTC.
/// Display its year, month and day without any time zone conversion.
DateTime parseLocalDay(String value) {
  if (!RegExp(r'^\d{4}-\d{2}-\d{2}$').hasMatch(value)) {
    throw const FormatException('Invalid date');
  }
  return DateTime.parse('${value}T00:00:00Z');
}
