import '../../deliveries/domain/delivery.dart';
import '../../deliveries/domain/delivery_draft.dart';
import 'incident.dart';
import 'transfer.dart';

/// How the operation ended for this driver.
enum HistoryOutcome { completed, failed, transferred, reassigned, cancelled }

HistoryOutcome _outcome(Json json) =>
    HistoryOutcome.values.byName((json['outcome'] as String).toLowerCase());

/// All the criteria combine.
class HistoryFilter {
  const HistoryFilter({this.search = '', this.month, this.outcome});

  /// Part of the reference of a delivery or a route.
  final String search;

  /// First day of the month. Null for all dates.
  final DateTime? month;
  final HistoryOutcome? outcome;

  bool get isEmpty => search.isEmpty && month == null && outcome == null;
}

/// A delivery or a whole route that has ended.
class HistoryEntry {
  /// Null for a route.
  final String? deliveryId;
  final String reference;
  final HistoryOutcome outcome;
  final DateTime endedAt;
  final String routeReference;
  final String? pickupCity;
  final String? destinationCity;

  /// Null for a delivery.
  final int? completedStops;

  HistoryEntry.fromJson(Json json)
    : deliveryId = switch (json['type']) {
        'DELIVERY' => requireId(json['deliveryId'] as String),
        'ROUTE' => null,
        _ => throw const FormatException('Invalid history entry'),
      },
      reference = json['reference'] as String,
      outcome = _outcome(json),
      endedAt = parseInstant(json['endedAt'] as String),
      routeReference = (json['route'] as Json)['reference'] as String,
      pickupCity = json['pickupCity'] as String?,
      destinationCity = json['destinationCity'] as String?,
      completedStops = json['completedStops'] as int? {
    if (deliveryId == null
        ? completedStops == null
        : pickupCity == null || destinationCity == null) {
      throw const FormatException('Incomplete history entry');
    }
  }
}

class HistoryPage {
  final List<HistoryEntry> entries;
  final int page;
  final int totalPages;

  bool get isLast => page + 1 >= totalPages;

  HistoryPage.fromJson(Json json)
    : entries = List.unmodifiable(
        (json['content'] as List).cast<Json>().map(HistoryEntry.fromJson),
      ),
      page = json['page'] as int,
      totalPages = json['totalPages'] as int;
}

class HistoryIncident {
  final String reference;
  final IncidentReason reason;
  final DateTime reportedAt;

  HistoryIncident.fromJson(Json json)
    : reference = json['reference'] as String,
      reason = IncidentReason.fromCode(json['reason']),
      reportedAt = parseInstant(json['reportedAt'] as String);
}

class HistoryTransfer {
  final String incidentReference;
  final TransferRole role;
  final TransferParty from;
  final TransferParty to;
  final DateTime receivedAt;

  HistoryTransfer.fromJson(Json json)
    : incidentReference = json['incidentReference'] as String,
      role = TransferRole.values.byName((json['role'] as String).toLowerCase()),
      from = TransferParty.fromJson(json['from'] as Json),
      to = TransferParty.fromJson(json['to'] as Json),
      receivedAt = parseInstant(json['receivedAt'] as String);
}

/// Read only. The server sends no street, position, contact or code.
class HistoryDetails {
  final String deliveryId;
  final String reference;
  final HistoryOutcome outcome;
  final DateTime endedAt;
  final String routeReference;
  final String pickupCity;
  final String destinationCity;

  /// Reported by this driver, the latest first.
  final List<HistoryIncident> incidents;
  final HistoryTransfer? transfer;

  HistoryDetails.fromJson(Json json)
    : deliveryId = requireId(json['deliveryId'] as String),
      reference = json['reference'] as String,
      outcome = _outcome(json),
      endedAt = parseInstant(json['endedAt'] as String),
      routeReference = (json['route'] as Json)['reference'] as String,
      pickupCity = json['pickupCity'] as String,
      destinationCity = json['destinationCity'] as String,
      incidents = List.unmodifiable(
        (json['incidents'] as List).cast<Json>().map(HistoryIncident.fromJson),
      ),
      transfer = switch (json['transfer']) {
        final Json transfer => HistoryTransfer.fromJson(transfer),
        _ => null,
      };
}
