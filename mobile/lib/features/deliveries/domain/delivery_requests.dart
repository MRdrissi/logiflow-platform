import 'package:uuid/uuid.dart';

import 'delivery.dart';
import 'delivery_draft.dart';

/// A quote binds the exact submitted draft to one logical confirmation.
/// Reuse this instance after a timeout. Edits require a new quote.
class DeliveryQuote {
  final DeliveryDraft draft;
  final String quoteId;
  final MadPrice price;
  final double distanceKm;
  final int estimatedDurationMinutes;
  final String commandKey = const Uuid().v4();

  DeliveryQuote.fromJson(this.draft, Json json)
    : quoteId = requireId(json['quoteId'] as String),
      price = MadPrice.fromJson(json['price'] as Json),
      distanceKm = (json['distanceKm'] as num).toDouble(),
      estimatedDurationMinutes = json['estimatedDurationMinutes'] as int {
    if (!distanceKm.isFinite ||
        distanceKm < 0 ||
        estimatedDurationMinutes < 0) {
      throw const FormatException('Invalid route estimate');
    }
  }

  Json confirmationJson() => {'quoteId': quoteId, ...draft.toJson()};
}

class CancelDelivery {
  final String deliveryId;
  final int expectedVersion;
  final CancellationReason reason;
  final String? comment;
  final String commandKey = const Uuid().v4();

  CancelDelivery._(
    this.deliveryId,
    this.expectedVersion,
    this.reason,
    this.comment,
  );

  factory CancelDelivery(
    Delivery delivery,
    CancellationReason reason, {
    String? comment,
  }) {
    if (!delivery.canCancel) throw StateError('Delivery cannot be cancelled');
    final text = comment?.trim() ?? '';
    if ((reason == CancellationReason.other && text.isEmpty) ||
        (comment?.length ?? 0) > 500) {
      throw ArgumentError('Invalid cancellation comment');
    }
    return CancelDelivery._(
      delivery.id,
      delivery.version!,
      reason,
      text.isEmpty ? null : text,
    );
  }

  Json toJson() => {
    'expectedVersion': expectedVersion,
    'reason': reason.code,
    'comment': comment,
  };
}

enum DeliveryTab { all, active, history }

class DeliveryQuery {
  final int page;
  final int size;
  final DeliveryTab tab;
  final String? search;
  final Set<DeliveryStatus> statuses;
  final DateTime? createdFrom;
  final DateTime? createdTo;
  final bool ascending;

  const DeliveryQuery({
    this.page = 0,
    this.size = 20,
    this.tab = DeliveryTab.all,
    this.search,
    this.statuses = const {},
    this.createdFrom,
    this.createdTo,
    this.ascending = false,
  });

  Map<String, dynamic> toQuery() {
    if (page < 0 || size < 1 || size > 100) {
      throw ArgumentError('Invalid page or size');
    }
    final from = createdFrom;
    final to = createdTo;
    if (from != null && to != null && from.isAfter(to)) {
      throw ArgumentError('Inverted date range');
    }
    final term = search?.trim() ?? '';
    return {
      'page': page.toString(),
      'size': size.toString(),
      'tab': tab.name.toUpperCase(),
      if (term.isNotEmpty) 'search': term,
      if (statuses.isNotEmpty)
        'statuses': statuses.map((s) => s.name.toUpperCase()).toList(),
      if (from != null) 'createdFrom': utcInstant(from),
      if (to != null) 'createdTo': utcInstant(to),
      'sort': ascending ? 'createdAt,asc' : 'createdAt,desc',
    };
  }
}
