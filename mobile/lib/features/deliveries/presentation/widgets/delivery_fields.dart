import 'package:flutter/material.dart';
import 'package:latlong2/latlong.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import '../../domain/delivery_draft.dart';
import '../delivery_form.dart';

typedef PickPin = Future<LatLng?> Function(BuildContext, LatLng?);

typedef PickTime = Future<DateTime?> Function(BuildContext, DateTime?);

Future<DateTime?> pickSchedule(BuildContext context, DateTime? previous) async {
  final now = DateTime.now();

  final initial = previous == null || previous.isBefore(now)
      ? now.add(const Duration(hours: 1))
      : previous;

  final day = await showDatePicker(
    context: context,
    initialDate: initial,
    firstDate: DateUtils.dateOnly(now),
    lastDate: DateTime(9999, 12, 31),
  );

  if (day == null || !context.mounted) {
    return null;
  }

  final time = await showTimePicker(
    context: context,
    initialTime: TimeOfDay.fromDateTime(initial),
  );

  if (time == null) {
    return null;
  }

  return DateTime(day.year, day.month, day.day, time.hour, time.minute);
}

Widget field(
  String label,
  String initial,
  ValueChanged<String> change, {
  String? Function(String?)? validate,
  TextInputType? keyboard,
  int? limit,
  String? unit,
  int lines = 1,
}) => Padding(
  padding: const EdgeInsets.only(bottom: 16),
  child: TextFormField(
    key: ValueKey(label),
    initialValue: initial,
    onChanged: change,
    keyboardType: keyboard,
    validator: validate ?? requiredText,
    maxLength: limit,
    maxLines: lines,
    decoration: InputDecoration(
      labelText: label,
      suffixText: unit,
      border: const OutlineInputBorder(),
      counterText: '',
    ),
  ),
);

class StopFields extends StatefulWidget {
  final StopInput stop;
  final bool pickup;
  final PickPin choosePin;
  final PickTime chooseTime;

  const StopFields({
    super.key,
    required this.stop,
    required this.pickup,
    required this.choosePin,
    required this.chooseTime,
  });

  @override
  State<StopFields> createState() => _StopFieldsState();
}

class _StopFieldsState extends State<StopFields> {
  final pinKey = GlobalKey<FormFieldState<LatLng>>();

  void invalidatePin() {
    if (widget.stop.location == null) {
      return;
    }

    widget.stop.location = null;
    pinKey.currentState?.didChange(null);
  }

  String display(DateTime date) {
    final local = MaterialLocalizations.of(context);

    return '${local.formatShortDate(date)} · '
        '${local.formatTimeOfDay(TimeOfDay.fromDateTime(date), alwaysUse24HourFormat: true)}';
  }

  @override
  Widget build(BuildContext context) {
    final s = widget.stop;
    final label = widget.pickup ? 'Pickup' : 'Drop-off';

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        field(
          widget.pickup ? 'Sender name' : 'Recipient name',
          s.name,
          (v) => s.name = v,
        ),

        field(
          'Phone number',
          s.phone,
          (v) => s.phone = v,
          keyboard: TextInputType.phone,
          validate: (v) {
            final number = (v ?? '').trim();

            if (!RegExp(r'^\+?[0-9 ().-]+$').hasMatch(number) ||
                !number.contains(RegExp(r'\d'))) {
              return 'Enter a valid phone number';
            }

            return null;
          },
        ),

        field('$label address', s.street, (v) {
          s.street = v;
          invalidatePin();
        }, limit: 255),

        field('City', s.city, (v) {
          s.city = v;
          invalidatePin();
        }, limit: 100),

        field(
          'Country code',
          s.country,
          (v) {
            s.country = v;
            invalidatePin();
          },
          limit: 2,
          validate: (v) => RegExp(r'^[a-zA-Z]{2}$').hasMatch(v ?? '')
              ? null
              : 'Use a two-letter code',
        ),

        field(
          'Postal code (optional)',
          s.postalCode,
          (v) {
            s.postalCode = v;
            invalidatePin();
          },
          limit: 20,
          validate: (_) => null,
        ),

        FormField<LatLng>(
          key: pinKey,
          initialValue: s.location,
          validator: (v) => v == null ? 'Select a location on the map' : null,
          builder: (state) {
            final pin = state.value;

            return InputDecorator(
              decoration: InputDecoration(
                border: InputBorder.none,
                errorText: state.errorText,
              ),
              child: FilledButton.tonalIcon(
                icon: const Icon(LucideIcons.mapPin),
                label: Text(
                  pin == null
                      ? 'Select location on map'
                      : '${pin.latitude.toStringAsFixed(5)}, '
                            '${pin.longitude.toStringAsFixed(5)}',
                ),
                onPressed: () async {
                  final result = await widget.choosePin(context, pin);

                  if (result == null || !state.mounted) {
                    return;
                  }

                  s.location = result;

                  state.didChange(result);
                  state.validate();
                },
              ),
            );
          },
        ),

        FormField<DateTime>(
          initialValue: s.center,
          validator: (v) {
            if (v == null) {
              return 'Select date and time';
            }

            if (widget.pickup && pickupInPast(v, DateTime.now())) {
              return 'Pickup starts in the past';
            }

            return null;
          },
          builder: (state) {
            final center = state.value;

            final window = center == null ? null : TimeWindow.around(center);

            return InputDecorator(
              decoration: InputDecoration(
                border: InputBorder.none,
                errorText: state.errorText,
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  OutlinedButton.icon(
                    icon: const Icon(LucideIcons.calendar),
                    label: Text(
                      center == null ? '$label date & time' : display(center),
                    ),
                    onPressed: () async {
                      final result = await widget.chooseTime(context, center);

                      if (result == null || !state.mounted) {
                        return;
                      }

                      s.center = result;

                      state.didChange(result);
                      state.validate();
                    },
                  ),

                  if (window != null)
                    Card(
                      color: Theme.of(context).colorScheme.primaryContainer,
                      child: Padding(
                        padding: const EdgeInsets.all(12),
                        child: Text(
                          '$label availability window\n'
                          '${display(window.startAt)} – '
                          '${display(window.endAt)}\n'
                          '30 minutes (±15 min)',
                        ),
                      ),
                    ),
                ],
              ),
            );
          },
        ),

        const SizedBox(height: 12),

        field(
          '$label instructions (optional)',
          s.instructions,
          (v) => s.instructions = v,
          limit: 500,
          lines: 3,
          validate: (_) => null,
        ),
      ],
    );
  }
}

class ParcelFields extends StatelessWidget {
  final ParcelInput input;

  const ParcelFields({super.key, required this.input});

  Widget measure(
    String label,
    String value,
    ValueChanged<String> change, {
    bool weight = false,
  }) => field(
    label,
    value,
    change,
    unit: weight ? 'kg' : 'cm',
    keyboard: const TextInputType.numberWithOptions(decimal: true),
    validate: (v) {
      final text = (v ?? '').trim().replaceAll(',', '.');

      if (measurement(text) == null) {
        return 'Enter a positive value';
      }

      if (weight && text.contains('.') && text.split('.').last.length > 3) {
        return 'Use up to 3 decimal places';
      }

      return null;
    },
  );

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      DropdownButtonFormField<ParcelCategory>(
        initialValue: input.category,
        decoration: const InputDecoration(
          labelText: 'Package category',
          border: OutlineInputBorder(),
        ),
        items: [
          for (final c in ParcelCategory.values)
            DropdownMenuItem(
              value: c,
              child: Text(c.name[0].toUpperCase() + c.name.substring(1)),
            ),
        ],
        onChanged: (v) => input.category = v,
        validator: (v) => v == null ? 'Select a category' : null,
      ),

      const SizedBox(height: 16),

      field(
        'Description',
        input.description,
        (v) => input.description = v,
        limit: 255,
      ),

      measure('Weight', input.kg, (v) => input.kg = v, weight: true),

      measure('Length', input.length, (v) => input.length = v),

      measure('Width', input.width, (v) => input.width = v),

      measure('Height', input.height, (v) => input.height = v),

      FormField<bool>(
        initialValue: input.fragile,
        builder: (state) => SwitchListTile(
          title: const Text('Fragile package'),
          value: state.value!,
          onChanged: (v) {
            input.fragile = v;
            state.didChange(v);
          },
        ),
      ),
    ],
  );
}
