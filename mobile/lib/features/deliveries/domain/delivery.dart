import 'delivery_draft.dart';

enum DeliveryStatus {
  requested('REQUESTED', 'Pending'),
  scheduled('SCHEDULED', 'Scheduled'),
  pickingUp('PICKING_UP', 'Picking up'),
  inTransit('IN_TRANSIT', 'In transit'),
  delivered('DELIVERED', 'Delivered'),

  /// Closed by the system after a failed pickup or a returned parcel.
  failed('FAILED', 'Failed'),
  cancelled('CANCELLED', 'Cancelled');

  const DeliveryStatus(this.code, this.label);
  final String code;
  final String label;

  bool get isActive => this != delivered && this != failed && this != cancelled;

  /// CLI-05. A driver can be contacted from the assignment.
  bool get hasDriver =>
      this == scheduled || this == pickingUp || this == inTransit;

  /// CLI-07. The departure to the pickup ends the right to cancel.
  bool get isCancellable => this == requested || this == scheduled;

  /// CLI-05. The driver can be followed from the departure to the handover.
  bool get isTrackable => this == pickingUp || this == inTransit;
}

/// The latest problem of a delivery in progress. Its status does not change.
enum DeliveryAlert {
  interrupted('INTERRUPTED'),
  absence('ABSENCE'),
  delayed('DELAYED'),
  returning('RETURN');

  const DeliveryAlert(this.code);
  final String code;
}

/// What the server lets the client do now.
enum DeliveryAction {
  cancel('CANCEL'),
  contactDriver('CONTACT_DRIVER');

  const DeliveryAction(this.code);
  final String code;
}

enum CancellationReason {
  noLongerNeeded('NO_LONGER_NEEDED'),
  incorrectInformation('INCORRECT_INFORMATION'),
  changeOfPlans('CHANGE_OF_PLANS'),
  timingNoLongerWorks('TIMING_NO_LONGER_WORKS'),
  other('OTHER');

  const CancellationReason(this.code);
  final String code;
}

class MadPrice {
  final int centimes;
  const MadPrice._(this.centimes);

  factory MadPrice.fromJson(Json json) {
    final amount = json['amount'];
    if (json['currency'] != 'MAD' || amount is! num) {
      throw const FormatException('Expected MAD price');
    }
    final parts = RegExp(r'^(\d+)(?:\.(\d{1,2}))?$')
        .firstMatch(amount.toString());
    if (parts == null) throw const FormatException('Invalid MAD amount');
    final cents = (parts[2] ?? '').padRight(2, '0');
    return MadPrice._(int.parse('${parts[1]}$cents'));
  }
}

String requireId(String id) {
  if (!RegExp(r'^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$')
      .hasMatch(id)) {
    throw const FormatException('Invalid UUID');
  }
  return id;
}

DeliveryStatus _status(String value) => DeliveryStatus.values.firstWhere(
  (status) => status.code == value,
  orElse: () => throw const FormatException('Invalid delivery status'),
);

/// An unknown alert or action is ignored: the delivery stays readable.
DeliveryAlert? _alert(String? value) =>
    DeliveryAlert.values.where((alert) => alert.code == value).firstOrNull;

Set<DeliveryAction>? _actions(List<dynamic>? codes) => codes == null
    ? null
    : Set.unmodifiable(
        DeliveryAction.values.where((action) => codes.contains(action.code)),
      );

DateTime? _instant(String? value) => value == null ? null : parseInstant(value);

/// Older projections can omit some groups. Never synthesize contact or price.
class RecordedPoint {
  final Contact? contact;
  final DeliveryAddress? address;
  final TimeWindow? timeWindow;
  final String? instructions;

  RecordedPoint.fromJson(Json json)
    : contact = _optional(
        json['contact'],
        Contact.fromJson,
        requiredFields: const ['fullName', 'phoneNumber'],
      ),
      address = _optional(
        json['address'],
        DeliveryAddress.fromJson,
        requiredFields: const ['street', 'city', 'countryCode'],
      ),
      timeWindow = _optional(
        json['timeWindow'],
        TimeWindow.fromJson,
        requiredFields: const ['startAt', 'endAt'],
      ),
      instructions = json['instructions'] as String?;
}

class CancellationDetails {
  final CancellationReason reason;
  final String? comment;

  CancellationDetails.fromJson(Json json)
    : reason = CancellationReason.values.firstWhere(
        (r) => r.code == json['reason'],
        orElse: () =>
            throw const FormatException('Invalid cancellation reason'),
      ),
      comment = json['comment'] as String?;
}

/// Contact of the driver in charge. The server decides when it is visible.
class AssignedDriver {
  final String name;
  final String phoneNumber;
  final String vehicle;

  AssignedDriver.fromJson(Json json)
    : name = json['name'] as String,
      phoneNumber = json['phoneNumber'] as String,
      vehicle = json['vehicle'] as String;
}

class Delivery {
  final String id;
  final String reference;
  final String? clientId;
  final DeliveryStatus status;
  final int? version;
  final RecordedPoint? pickup;
  final RecordedPoint? destination;
  final Parcel? parcel;
  final MadPrice? price;
  final CancellationDetails? cancellation;
  final AssignedDriver? driver;
  final DeliveryAlert? alert;

  /// Null when the server does not send them: the status then decides.
  final Set<DeliveryAction>? allowedActions;
  final DateTime? createdAt;
  final DateTime? updatedAt;

  bool get canCancel =>
      _allows(DeliveryAction.cancel, status.isCancellable) &&
      (version ?? 0) > 0;

  bool get canContactDriver =>
      driver != null && _allows(DeliveryAction.contactDriver, status.hasDriver);

  bool _allows(DeliveryAction action, bool byStatus) =>
      allowedActions?.contains(action) ?? byStatus;

  Delivery.fromJson(Json json)
    : id = requireId(json['id'] as String),
      reference = json['reference'] as String,
      clientId = json['clientId'] as String?,
      status = _status(json['status'] as String),
      version = json['version'] as int?,
      pickup = _optional(json['pickup'], RecordedPoint.fromJson),
      destination = _optional(json['destination'], RecordedPoint.fromJson),
      parcel = _optional(
        json['parcel'],
        Parcel.fromJson,
        requiredFields: const [
          'category',
          'description',
          'fragile',
          'weightKg',
          'lengthCm',
          'widthCm',
          'heightCm',
        ],
      ),
      price = _optional(
        json['price'],
        MadPrice.fromJson,
        requiredFields: const ['amount', 'currency'],
      ),
      cancellation = _optional(
        json['cancellation'],
        CancellationDetails.fromJson,
        requiredFields: const ['reason'],
      ),
      driver = _optional(
        json['driver'],
        AssignedDriver.fromJson,
        requiredFields: const ['name', 'phoneNumber', 'vehicle'],
      ),
      alert = _alert(json['alert'] as String?),
      allowedActions = _actions(json['allowedActions'] as List?),
      createdAt = _instant(json['createdAt'] as String?),
      updatedAt = _instant(json['updatedAt'] as String?);
}

T? _optional<T>(
  Object? value,
  T Function(Json) decode, {
  List<String> requiredFields = const [],
}) {
  if (value == null) return null;
  final json = value as Json;
  if (requiredFields.any((key) => json[key] == null)) return null;
  return decode(json);
}

class DeliveryPage {
  final List<Delivery> content;
  final int page;
  final int size;
  final int totalElements;
  final int totalPages;

  DeliveryPage.fromJson(Json json)
    : content = List.unmodifiable(
        (json['content'] as List).cast<Json>().map(Delivery.fromJson),
      ),
      page = json['page'] as int,
      size = json['size'] as int,
      totalElements = json['totalElements'] as int,
      totalPages = json['totalPages'] as int;
}

class DeliveryEvent {
  final String type;
  final DeliveryStatus? status;
  final int? version;
  final DateTime? occurredAt;

  /// For a failed attempt: PICKUP, DROP_OFF or RETURN, with its rank.
  final String? operation;
  final int? attempt;

  /// For a resumed delivery: the new forecast and its delay after the window.
  final DateTime? estimatedArrivalAt;
  final int? delayMinutes;

  DeliveryEvent.fromJson(Json json)
    : type = json['type'] as String,
      status = json['status'] == null
          ? null
          : _status(json['status'] as String),
      version = json['version'] as int?,
      occurredAt = _instant(json['occurredAt'] as String?),
      operation = json['operation'] as String?,
      attempt = json['attempt'] as int?,
      estimatedArrivalAt = _instant(json['estimatedArrivalAt'] as String?),
      delayMinutes = json['delayMinutes'] as int?;
}

class DeliveryHistory {
  final String deliveryId;
  final List<DeliveryEvent> events;

  DeliveryHistory.fromJson(Json json)
    : deliveryId = requireId(json['deliveryId'] as String),
      events = List.unmodifiable(
        (json['events'] as List).cast<Json>().map(DeliveryEvent.fromJson),
      );
}
