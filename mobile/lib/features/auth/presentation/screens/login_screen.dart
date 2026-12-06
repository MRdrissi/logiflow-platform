import 'package:flutter/material.dart';

import '../widgets/auth_layout.dart';
import 'loading_screen.dart';
import 'error_screen.dart';

enum LoginStatus { idle, loading, failure }

class LoginScreen extends StatefulWidget {
  final Future<void> Function() onSignIn;

  const LoginScreen({super.key, required this.onSignIn});

  @override
  State<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends State<LoginScreen> {
  LoginStatus _status = LoginStatus.idle;

  Future<void> _signIn() async {
    if (_status == LoginStatus.loading) {
      return;
    }

    setState(() {
      _status = LoginStatus.loading;
    });

    try {
      await widget.onSignIn();

      if (!mounted) return;

      setState(() {
        _status = LoginStatus.idle;
      });

      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Authentication successful'),
          duration: Duration(seconds: 5),
        ),
      );
    } catch (_) {
      if (!mounted) return;

      setState(() {
        _status = LoginStatus.failure;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    if (_status == LoginStatus.loading) {
      return const LoadingScreen();
    }

    if (_status == LoginStatus.failure) {
      return ErrorScreen(
        message: 'Unable to sign in. Please try again.',
        onRetry: () {
          setState(() {
            _status = LoginStatus.idle;
          });
        },
      );
    }

    return AuthLayout(
      showAppBar: true,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Icon(
            Icons.account_circle_outlined,
            size: 80,
            color: Theme.of(context).colorScheme.primary,
          ),
          const SizedBox(height: 24),
          Text(
            'Welcome back',
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.headlineMedium,
          ),
          const SizedBox(height: 12),
          const Text('Sign in to your account', textAlign: TextAlign.center),
          const SizedBox(height: 32),
          FilledButton(
            onPressed: _signIn,
            child: const Text('Sign in securely'),
          ),
          const SizedBox(height: 16),
          const Text(
            'Secure LogiFlow authentication',
            textAlign: TextAlign.center,
          ),
        ],
      ),
    );
  }
}
