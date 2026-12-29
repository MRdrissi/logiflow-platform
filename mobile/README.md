# LogiFlow Mobile

Flutter application for LogiFlow clients and drivers,
targeting Android and iOS.

Flutter Web is used for local development, integration
testing and demonstrations.

## 1. Prerequisites

- Flutter SDK 3.47.6 (stable)
- Dart SDK 3.13.5 (included with Flutter)
- IntelliJ IDEA with Flutter and Dart plugins
- Microsoft Edge for web development
- Android SDK and Java 17 for native Android development

Native iOS development requires macOS and Xcode.

Verify the development environment:

```powershell
flutter --version
dart --version
flutter doctor -v
flutter devices
```

An Android emulator, Google Chrome and Visual Studio
are not required for local development with Edge.

## 2. IntelliJ IDEA Configuration

Open the LogiFlow monorepo in IntelliJ IDEA.

### Flutter SDK

Navigate to:

File > Settings > Languages & Frameworks > Flutter

Set the Flutter SDK path to your local Flutter
installation directory.

### Dart SDK

Navigate to:

File > Settings > Languages & Frameworks > Dart

Enable Dart support and configure the SDK path:

`<FLUTTER_SDK>/bin/cache/dart-sdk`

Enable Dart support for the mobile module, or for the
root module if mobile is not imported separately.

No standalone Dart SDK installation is required.

### Run Configuration

Navigate to:

Run > Edit Configurations > Add > Flutter

Configure:

| Parameter | Value |
|---|---|
| Name | LogiFlow Mobile |
| Dart entrypoint | mobile/lib/main.dart |
| Working directory | mobile/ |
| Additional run args | --web-hostname=localhost --web-port=6062 |
| Device | Edge (web) |

Paths are relative to the repository root.

## 3. Local Development

From the repository root:

```powershell
cd mobile

flutter pub get

flutter run -d edge --web-hostname=localhost --web-port=6062
```

Application URL:

`http://localhost:6062`

The port must remain consistent with the Keycloak
redirect URIs and API Gateway CORS configuration.

## 4. Infrastructure Endpoints

| Component | Local URL |
|---|---|
| Flutter Web | http://localhost:6062 |
| Keycloak | http://localhost:6061 |
| API Gateway | http://localhost:6064 |

Keycloak realm: `smartdelivery`

These URLs apply to development on the host machine.
Physical mobile devices require reachable network endpoints.

## 5. Validation

```powershell
flutter analyze

flutter test
```

The integration tests are skipped by default. With Keycloak, the API
Gateway and the Backend API running, execute from the repository root:

```powershell
$env:KEYCLOAK_TEST_CLIENT_PASSWORD = ((Get-Content .env |
    Where-Object { $_ -match '^KEYCLOAK_TEST_CLIENT_PASSWORD=' }) -replace '^KEYCLOAK_TEST_CLIENT_PASSWORD=', '')

Push-Location mobile
try {
    flutter test test/integration
} finally {
    Pop-Location
    Remove-Item Env:KEYCLOAK_TEST_CLIENT_PASSWORD
}
```

The driver test needs a real driver account and the Driver Service. It
starts then ends the shift when the driver is offline, reads the missions
and the routes, and never acknowledges a mission. From `mobile/`:

```powershell
$env:LOGIFLOW_DRIVER_EMAIL = Read-Host "Driver email"
$env:LOGIFLOW_DRIVER_PASSWORD = [Net.NetworkCredential]::new('', (Read-Host "Password" -AsSecureString)).Password
flutter test test/integration/driver_gateway_test.dart
Remove-Item Env:LOGIFLOW_DRIVER_EMAIL, Env:LOGIFLOW_DRIVER_PASSWORD
```

## 6. Docker

The multi-stage `Dockerfile` runs the tests, builds Flutter Web
and serves it with a non-root Nginx on port 6062.

From the repository root:

```powershell
docker compose up -d --build --wait flutter-web
```

The API Gateway and Keycloak URLs are compiled into the
application: rebuild the image after changing them.
Never pass secrets as build arguments.

The container and `flutter run` share port 6062.
Stop the container before local development or before
running the scripts in `tests/oidc/`:

```powershell
docker compose stop flutter-web
```

## 7. Development Guidelines

- Maintain a single codebase for Android, iOS and Web.
- Use Flutter Web for daily development.
- Validate native features on physical mobile devices.
- Access backend business endpoints through the API Gateway.
- Commit pubspec.lock to ensure reproducible dependencies.
- Never commit local IDE settings, generated build files,
  credentials or tokens.