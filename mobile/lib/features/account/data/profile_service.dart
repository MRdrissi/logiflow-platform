import '../../../core/network/api_client.dart';

class UserProfile {
  final String subject;
  final String username;
  final List<String> roles;

  const UserProfile({
    required this.subject,
    required this.username,
    required this.roles,
  });
}

class ProfileService {
  final ApiClient _apiClient;

  const ProfileService(this._apiClient);

  Future<UserProfile> fetchProfile() async {
    final body = await _apiClient.getJson('/api/me');

    if (body
        case {
          'subject': final String subject,
          'username': final String username,
          'roles': final List<dynamic> roles,
        }
        when roles.every((role) => role is String)) {
      return UserProfile(
        subject: subject,
        username: username,
        roles: roles.cast<String>(),
      );
    }

    throw const ApiException(ApiFailure.unavailable);
  }
}
