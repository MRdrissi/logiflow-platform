import 'package:flutter/material.dart';

import 'app.dart';
import 'features/auth/data/services/oidc_service.dart';

void main() async {
  WidgetsFlutterBinding.ensureInitialized();

  final oidcService = OidcService();

  await oidcService.initialize();

  runApp(LogiFlowApp(onSignIn: oidcService.signIn));
}
