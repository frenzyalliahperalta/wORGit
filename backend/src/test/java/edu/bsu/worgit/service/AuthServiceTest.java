package edu.bsu.worgit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.bsu.worgit.domain.AvatarRows;
import edu.bsu.worgit.domain.Gender;
import edu.bsu.worgit.domain.NotificationType;
import edu.bsu.worgit.domain.Role;
import edu.bsu.worgit.domain.UserAccount;
import edu.bsu.worgit.exception.AuthenticationException;
import edu.bsu.worgit.exception.TooManyAttemptsException;
import edu.bsu.worgit.repository.AvatarRepository;
import edu.bsu.worgit.security.JwtService;
import edu.bsu.worgit.security.LoginRateLimiter;
import edu.bsu.worgit.support.FakeUserRepository;
import edu.bsu.worgit.support.FakeWorld;
import edu.bsu.worgit.support.TestClock;
import edu.bsu.worgit.support.TestData;

class AuthServiceTest {

    private static final String IP = "10.0.0.1";

    private FakeUserRepository users;
    private JwtService jwt;
    private AuthService auth;
    private MemoryAvatars avatars;
    private FakeWorld notices;

    /** Avatar columns of users, in memory. broken = the database answers with an error (e.g. no migration). */
    static final class MemoryAvatars implements AvatarRepository {
        final Map<String, AvatarRows.AvatarState> states = new HashMap<>();
        boolean broken;

        private AvatarRows.AvatarState get(String id) {
            if (broken) {
                throw new IllegalStateException("column users.avatar_notice_sent does not exist");
            }
            return states.getOrDefault(id, AvatarRows.AvatarState.NONE);
        }

        @Override
        public List<AvatarRows.AvatarOption> options() {
            return List.of();
        }

        @Override
        public Optional<AvatarRows.AvatarOption> findOption(String avatarId) {
            return Optional.empty();
        }

        @Override
        public Optional<AvatarRows.AvatarState> findState(String userId) {
            return Optional.of(get(userId));
        }

        @Override
        public void updateAvatar(String userId, String avatarId) {
            AvatarRows.AvatarState s = get(userId);
            states.put(userId, new AvatarRows.AvatarState(s.gender(), avatarId, s.noticeSent()));
        }

        @Override
        public void updateGender(String userId, Gender gender) {
            AvatarRows.AvatarState s = get(userId);
            states.put(userId, new AvatarRows.AvatarState(gender, s.avatarId(), s.noticeSent()));
        }

        @Override
        public boolean markNoticeSent(String userId) {
            AvatarRows.AvatarState s = get(userId);
            if (s.noticeSent()) {
                return false;
            }
            states.put(userId, new AvatarRows.AvatarState(s.gender(), s.avatarId(), true));
            return true;
        }
    }

    @BeforeEach
    void setUp() {
        TestClock clock = new TestClock();
        users = new FakeUserRepository()
                .add(TestData.account("23-10457", Role.STUDENT, "correct-horse"))
                .add(TestData.account("ADM-001", Role.ORGANIZATION_FACILITATOR, "correct-horse", UUID.randomUUID()))
                .add(TestData.account("ADM-002", Role.SYSTEM_ADMINISTRATOR, "correct-horse"))
                .add(TestData.account("ADM-003", Role.FACULTY_ADVISER, "correct-horse", UUID.randomUUID()));
        jwt = new JwtService(TestData.props(), clock);
        avatars = new MemoryAvatars();
        notices = new FakeWorld();
        auth = new AuthService(users, TestData.ENCODER, jwt, new LoginRateLimiter(TestData.props(), clock),
                new AvatarService(avatars, notices));
    }

    @Test
    void studentLogsInAndLandsOnTheStudentDashboard() {
        LoginResult result = auth.login("23-10457", "correct-horse", IP);
        assertThat(result.user().role()).isEqualTo(Role.STUDENT);
        assertThat(result.user().role().homeScreen()).isEqualTo("ST-01");
        assertThat(jwt.parseUserId(result.token())).contains("23-10457");
    }

    @Test
    void everyStaffRoleLandsOnTheAdminDashboard() {
        for (String id : new String[] { "ADM-001", "ADM-002", "ADM-003" }) {
            LoginResult result = auth.login(id, "correct-horse", IP);
            assertThat(result.user().role().homeScreen()).as(id).isEqualTo("AD-01");
        }
        assertThat(auth.login("ADM-003", "correct-horse", IP).user().role()).isEqualTo(Role.FACULTY_ADVISER);
    }

    @Test
    void idIsTrimmed() {
        assertThat(auth.login("  23-10457 ", "correct-horse", IP).user().userId()).isEqualTo("23-10457");
    }

    @Test
    void wrongPasswordAndUnknownIdGiveTheSameError() {
        assertThatThrownBy(() -> auth.login("23-10457", "wrong-password", IP))
                .isInstanceOf(AuthenticationException.class).hasMessage("ID or password is incorrect");
        assertThatThrownBy(() -> auth.login("99-99999", "correct-horse", IP))
                .isInstanceOf(AuthenticationException.class).hasMessage("ID or password is incorrect");
        assertThatThrownBy(() -> auth.login(null, null, IP)).isInstanceOf(AuthenticationException.class);
    }

    @Test
    void aPlainTextPasswordInTheDatabaseNeverLogsAnyoneIn() {
        users.add(new UserAccount("23-00001", "Plain Text", "Plain", "23-00001@g.batstate-u.edu.ph",
                "secret123", Role.STUDENT, null));
        assertThatThrownBy(() -> auth.login("23-00001", "secret123", IP)).isInstanceOf(AuthenticationException.class);
    }

    @Test
    void fiveFailuresLockTheLoginEvenForTheRightPassword() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> auth.login("23-10457", "wrong-password", IP))
                    .isInstanceOf(AuthenticationException.class);
        }
        assertThatThrownBy(() -> auth.login("23-10457", "correct-horse", IP))
                .isInstanceOf(TooManyAttemptsException.class);
        // another client is not locked out
        assertThat(auth.login("23-10457", "correct-horse", "10.0.0.2").user().userId()).isEqualTo("23-10457");
    }

    @Test
    void aSuccessfulLoginResetsTheFailureCount() {
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> auth.login("23-10457", "wrong-password", IP))
                    .isInstanceOf(AuthenticationException.class);
        }
        auth.login("23-10457", "correct-horse", IP);
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> auth.login("23-10457", "wrong-password", IP))
                    .isInstanceOf(AuthenticationException.class);
        }
        assertThat(auth.login("23-10457", "correct-horse", IP)).isNotNull();
    }

    private long avatarNotices(String userId) {
        return notices.notifications().stream()
                .filter(n -> n.recipientId().equals(userId) && n.type() == NotificationType.AVATAR)
                .count();
    }

    @Test
    void theFirstLoginSendsTheAvatarNoticeOnce() {
        LoginResult first = auth.login("23-10457", "correct-horse", IP);
        assertThat(first.avatar().noticeSent()).isTrue();
        auth.login("23-10457", "correct-horse", IP);
        assertThat(avatarNotices("23-10457")).isEqualTo(1);
    }

    @Test
    void failedLoginsSendNoNotice() {
        assertThatThrownBy(() -> auth.login("23-10457", "wrong-password", IP))
                .isInstanceOf(AuthenticationException.class);
        assertThat(avatarNotices("23-10457")).isZero();
    }

    @Test
    void loginCarriesTheSavedAvatarAndGender() {
        avatars.states.put("ADM-001", new AvatarRows.AvatarState(Gender.MALE, "male-01", true));
        LoginResult result = auth.login("ADM-001", "correct-horse", IP);
        assertThat(result.avatar().avatarId()).isEqualTo("male-01");
        assertThat(result.avatar().gender()).isEqualTo(Gender.MALE);
        assertThat(avatarNotices("ADM-001")).isZero();   // already sent before
    }

    @Test
    void theSystemAdministratorHasNoAvatarAndNoNotice() {
        LoginResult result = auth.login("ADM-002", "correct-horse", IP);
        assertThat(result.avatar()).isEqualTo(AvatarRows.AvatarState.NONE);
        assertThat(avatarNotices("ADM-002")).isZero();
    }

    @Test
    void loginStillWorksWhenTheAvatarColumnsAreMissing() {
        avatars.broken = true;
        LoginResult result = auth.login("23-10457", "correct-horse", IP);
        assertThat(jwt.parseUserId(result.token())).contains("23-10457");
        assertThat(result.avatar()).isEqualTo(AvatarRows.AvatarState.NONE);
    }
}
