import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

import 'app.dart';

void main() {
  // Keeps only the icons in use: the package bundles seven icon fonts.
  LucideIcons.forceCompileTimeTreeShaking();

  WidgetsFlutterBinding.ensureInitialized();

  runApp(const LogiFlowApp());
}
