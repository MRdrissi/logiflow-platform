import 'package:flutter/material.dart';
import 'package:flutter_map/flutter_map.dart';
import 'package:latlong2/latlong.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:url_launcher/url_launcher.dart';

Future<LatLng?> pickLocation(BuildContext context, LatLng? current) =>
    Navigator.of(context).push<LatLng>(
      MaterialPageRoute(builder: (_) => LocationScreen(initial: current)),
    );

class LocationScreen extends StatefulWidget {
  final LatLng? initial;

  const LocationScreen({super.key, this.initial});

  @override
  State<LocationScreen> createState() => _LocationScreenState();
}

class _LocationScreenState extends State<LocationScreen> {
  late LatLng? pin = widget.initial;

  @override
  Widget build(BuildContext context) {
    final selected = pin;

    return Scaffold(
      appBar: AppBar(title: const Text('Select location')),
      body: SafeArea(
        child: Column(
          children: [
            const Padding(
              padding: EdgeInsets.all(12),
              child: Text('Zoom in and tap the exact address on the map.'),
            ),

            Expanded(
              child: Stack(
                children: [
                  FlutterMap(
                    options: MapOptions(
                      initialCenter:
                          widget.initial ?? const LatLng(34.0209, -6.8416),

                      initialZoom: widget.initial == null ? 12 : 16,

                      maxZoom: 19,

                      onTap: (_, point) {
                        setState(() {
                          pin = point;
                        });
                      },
                    ),

                    children: [
                      TileLayer(
                        urlTemplate:
                            'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
                        userAgentPackageName: 'com.logiflow.mobile',
                        maxNativeZoom: 19,
                      ),

                      if (selected != null)
                        MarkerLayer(
                          markers: [
                            Marker(
                              point: selected,
                              width: 40,
                              height: 40,
                              alignment: Alignment.topCenter,
                              child: Icon(
                                LucideIcons.mapPin,
                                size: 40,
                                color: Theme.of(context).colorScheme.primary,
                              ),
                            ),
                          ],
                        ),
                    ],
                  ),

                  Positioned(
                    right: 0,
                    bottom: 0,
                    child: Material(
                      child: TextButton(
                        onPressed: () => launchUrl(
                          Uri.parse('https://www.openstreetmap.org/copyright'),
                        ),
                        child: const Text('© OpenStreetMap contributors'),
                      ),
                    ),
                  ),
                ],
              ),
            ),

            if (selected != null)
              Text(
                '${selected.latitude.toStringAsFixed(5)}, '
                '${selected.longitude.toStringAsFixed(5)}',
              ),

            Padding(
              padding: const EdgeInsets.all(16),
              child: SizedBox(
                width: double.infinity,
                child: FilledButton(
                  onPressed: selected == null
                      ? null
                      : () => Navigator.pop(context, selected),
                  child: const Text('Use this location'),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
