import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/features/deliveries/domain/delivery.dart';

import 'v2_fixtures.dart' as v2;

void main() {
  Delivery read(Map<String, dynamic> json, [List<String>? actions]) =>
      Delivery.fromJson({...json, 'allowedActions': actions});

  test('The server decides when it sends the allowed actions', () {
    final open = read(v2.scheduled, ['CANCEL', 'CONTACT_DRIVER']);
    expect(open.canCancel, isTrue);
    expect(open.canContactDriver, isTrue);

    final closed = read(v2.scheduled, []);
    expect(closed.canCancel, isFalse);
    expect(closed.canContactDriver, isFalse);
  });

  test('Without them, the status decides', () {
    expect(read(v2.requested).canCancel, isTrue);
    expect(read(v2.scheduled).canCancel, isTrue);
    expect(read(v2.scheduled).canContactDriver, isTrue);
    for (final json in [v2.pickingUp, v2.inTransit]) {
      expect(read(json).canCancel, isFalse);
      expect(read(json).canContactDriver, isTrue);
    }
    for (final json in [v2.delivered, v2.failed, v2.cancelled]) {
      expect(read(json).canCancel, isFalse);
      expect(read(json).canContactDriver, isFalse);
    }
  });

  test('An action needs its data and an unknown one is ignored', () {
    final delivery = read(
      {...v2.scheduled, 'version': null, 'driver': null},
      ['CANCEL', 'CONTACT_DRIVER', 'LATER_VERSION'],
    );
    expect(delivery.allowedActions, hasLength(2));
    expect(delivery.canCancel, isFalse);
    expect(delivery.canContactDriver, isFalse);
  });
}
