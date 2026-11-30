package edu.bsu.worgit.web;

import java.time.Instant;

import edu.bsu.worgit.domain.Permissions;
import edu.bsu.worgit.service.LoginResult;

/** What the app needs after login: the token, and where to go (home = ST-01 or AD-01 in the role's variant). */
public record LoginResponse(String token, String tokenType, Instant expiresAt, UserSummary user) {

    /**
     * avatarEnabled: false only for the System Administrator. avatarId left out = the neutral default.
     * gender left out = not answered yet (the app asks once, when avatarEnabled).
     */
    public record UserSummary(String userId, String displayName, String role, String home, boolean avatarEnabled,
                              String avatarId, String gender) {}

    public static LoginResponse from(LoginResult result) {
        var u = result.user();
        var a = result.avatar();
        boolean enabled = Permissions.hasAvatar(u.role());
        return new LoginResponse(result.token(), "Bearer", result.expiresAt(),
                new UserSummary(u.userId(), u.displayName(), u.role().name(), u.role().homeScreen(), enabled,
                        enabled && a != null ? a.avatarId() : null,
                        enabled && a != null && a.gender() != null ? a.gender().name() : null));
    }
}
