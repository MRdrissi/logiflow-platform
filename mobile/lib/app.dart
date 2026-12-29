import 'dart:async';

import 'package:flutter/material.dart';
import 'package:http/http.dart' as http;

import 'core/config/app_config.dart';
import 'core/network/api_client.dart';
import 'core/theme/app_theme.dart';

import 'features/account/data/profile_service.dart';
import 'features/account/presentation/profile_card.dart';

import 'features/auth/data/services/oidc_service.dart';
import 'features/auth/domain/authorization/role_guard.dart';
import 'features/auth/presentation/controllers/session_controller.dart';

import 'features/auth/presentation/screens/welcome_screen.dart';
import 'features/auth/presentation/screens/login_screen.dart';
import 'features/auth/presentation/screens/loading_screen.dart';
import 'features/auth/presentation/screens/error_screen.dart';
import 'features/auth/presentation/screens/access_denied_screen.dart';

import 'features/client/presentation/screens/client_home_screen.dart';
import 'features/deliveries/data/delivery_api_service.dart';
import 'features/deliveries/data/delivery_repository.dart';
import 'features/driver/data/driver_api_service.dart';
import 'features/driver/data/driver_repository.dart';
import 'features/driver/presentation/screens/driver_home_screen.dart';

class LogiFlowApp extends StatefulWidget {
  final OidcService Function() createService;

  final http.Client Function() createHttpClient;

  const LogiFlowApp({
    super.key,
    this.createService = OidcService.new,
    this.createHttpClient = http.Client.new,
  });

  @override
  State<LogiFlowApp> createState() => _LogiFlowAppState();
}

class _LogiFlowAppState extends State<LogiFlowApp> {
  late final SessionController _controller;
  late final ApiClient _apiClient;
  late final ProfileService _profileService;
  late final DeliveryRepository _deliveries;
  late final DriverRepository _driver;

  @override
  void initState() {
    super.initState();

    _controller = SessionController(widget.createService);

    _apiClient = ApiClient(
      client: widget.createHttpClient(),
      accessToken: () => _controller.accessToken,
      renewAccessToken: _controller.renewAccessToken,
    );

    _profileService = ProfileService(_apiClient);
    _deliveries = DeliveryRepository(DeliveryApiService(_apiClient));
    _driver = DriverRepository(DriverApiService(_apiClient));

    unawaited(_controller.initialize());
  }

  @override
  void dispose() {
    _apiClient.close();
    _controller.dispose();

    super.dispose();
  }

  Widget _buildAuthenticatedWorkspace() {
    final profileCard = ProfileCard(loadProfile: _profileService.fetchProfile);

    return switch (_controller.role) {
      MobileRole.client => ClientHomeScreen(
        deliveries: _deliveries,
        profileCard: profileCard,
        refreshCount: _controller.refreshCount,
        onRefresh: _controller.refresh,
        onSignOut: _controller.signOut,
      ),

      MobileRole.driver => DriverHomeScreen(
        repository: _driver,
        profileCard: profileCard,
        refreshCount: _controller.refreshCount,
        onRefresh: _controller.refresh,
        onSignOut: _controller.signOut,
      ),

      MobileRole.denied => AccessDeniedScreen(onSignOut: _controller.signOut),
    };
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: AppConfig.appName,
      debugShowCheckedModeBanner: false,
      theme: AppTheme.light,
      home: ListenableBuilder(
        listenable: _controller,
        builder: (context, child) {
          return switch (_controller.status) {
            SessionStatus.loading => LoadingScreen(
              message: _controller.message,
            ),

            SessionStatus.signedOut =>
              _controller.showLogin
                  ? LoginScreen(
                      onSignIn: _controller.signIn,
                      onBack: _controller.openWelcome,
                    )
                  : WelcomeScreen(onContinue: _controller.openLogin),

            SessionStatus.signedIn => _buildAuthenticatedWorkspace(),

            SessionStatus.failure => ErrorScreen(
              message: _controller.message,
              onRetry: _controller.retry,
            ),
          };
        },
      ),
    );
  }
}
