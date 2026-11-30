package edu.bsu.worgit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.bsu.worgit.domain.AuthenticatedUser;
import edu.bsu.worgit.domain.AvatarGroup;
import edu.bsu.worgit.domain.AvatarRows;
import edu.bsu.worgit.domain.Gender;
import edu.bsu.worgit.domain.Messages;
import edu.bsu.worgit.domain.NotificationType;
import edu.bsu.worgit.domain.Role;
import edu.bsu.worgit.exception.ForbiddenException;
import edu.bsu.worgit.exception.InvalidInputException;
import edu.bsu.worgit.support.FakePeople;
import edu.bsu.worgit.support.FakeWorld;

class AvatarServiceTest {

    private FakeWorld w;
    private FakePeople p;
    private AvatarService svc;
    private AuthenticatedUser andrea;
    private AuthenticatedUser frenzy;
    private AuthenticatedUser adviser;
    private AuthenticatedUser sysAdmin;

    @BeforeEach
    void setUp() {
        w = new FakeWorld();
        p = new FakePeople(w);
        andrea = p.student("25-09041", "Andrea", true, "Technology");
        frenzy = w.addStaff("ADM-001", Role.ORGANIZATION_FACILITATOR);
        adviser = w.addStaff("ADM-003", Role.FACULTY_ADVISER);
        sysAdmin = w.addStaff("ADM-002", Role.SYSTEM_ADMINISTRATOR);
        svc = new AvatarService(p, w);
    }

    private long avatarNotices(String userId) {
        return w.notifications().stream()
                .filter(n -> n.recipientId().equals(userId) && n.type() == NotificationType.AVATAR)
                .count();
    }

    @Test
    void everyoneStartsWithTheNeutralDefaultAndNoGender() {
        AvatarViews.AvatarCatalog c = svc.catalog(andrea);
        assertThat(c.avatarId()).isNull();
        assertThat(c.gender()).isNull();
    }

    @Test
    void retiredAvatarsAreNotOffered() {
        assertThat(svc.catalog(andrea).avatars()).extracting(AvatarViews.AvatarChoice::avatarId)
                .doesNotContain("retired-01")
                .contains("female-01", "male-01", "neutral-01");
    }

    @Test
    void withoutAGenderTheNeutralAvatarsComeFirst() {
        assertThat(svc.catalog(andrea).avatars().get(0).group()).isEqualTo(AvatarGroup.NEUTRAL);
    }

    @Test
    void ownGenderComesFirstButEveryAvatarStaysAvailable() {
        AvatarViews.AvatarCatalog c = svc.setGender(andrea, new AvatarViews.GenderInput("FEMALE"));
        assertThat(c.gender()).isEqualTo(Gender.FEMALE);
        assertThat(c.avatars()).extracting(AvatarViews.AvatarChoice::avatarId)
                .containsExactly("female-01", "female-02", "male-01", "male-02", "neutral-01");

        c = svc.setGender(andrea, new AvatarViews.GenderInput("MALE"));
        assertThat(c.avatars()).extracting(AvatarViews.AvatarChoice::avatarId)
                .containsExactly("male-01", "male-02", "female-01", "female-02", "neutral-01");

        c = svc.setGender(andrea, new AvatarViews.GenderInput("PREFER_NOT_TO_SAY"));
        assertThat(c.avatars().get(0).avatarId()).isEqualTo("neutral-01");
    }

    @Test
    void anyActiveAvatarCanBeChosenRegardlessOfGender() {
        svc.setGender(andrea, new AvatarViews.GenderInput("FEMALE"));
        assertThat(svc.choose(andrea, new AvatarViews.AvatarInput("male-02")).avatarId()).isEqualTo("male-02");
        assertThat(p.avatarStateOf("25-09041").avatarId()).isEqualTo("male-02");
    }

    @Test
    void nullGoesBackToTheNeutralDefault() {
        svc.choose(andrea, new AvatarViews.AvatarInput("female-01"));
        assertThat(svc.choose(andrea, new AvatarViews.AvatarInput(null)).avatarId()).isNull();
        svc.choose(andrea, new AvatarViews.AvatarInput("female-01"));
        assertThat(svc.choose(andrea, null).avatarId()).isNull();
    }

    @Test
    void unknownOrRetiredAvatarsAreRefusedAndNothingChanges() {
        svc.choose(andrea, new AvatarViews.AvatarInput("female-01"));
        for (String bad : new String[] { "nope", "retired-01", "", "FEMALE-01" }) {
            assertThatThrownBy(() -> svc.choose(andrea, new AvatarViews.AvatarInput(bad)))
                    .as(bad)
                    .isInstanceOf(InvalidInputException.class)
                    .hasMessage(Messages.AVATAR_UNKNOWN);
        }
        assertThat(p.avatarStateOf("25-09041").avatarId()).isEqualTo("female-01");
    }

    @Test
    void invalidGenderIsRefused() {
        for (String bad : new String[] { null, "", "male", "OTHER" }) {
            assertThatThrownBy(() -> svc.setGender(andrea, new AvatarViews.GenderInput(bad)))
                    .as(String.valueOf(bad))
                    .isInstanceOf(InvalidInputException.class)
                    .hasMessage(Messages.GENDER_INVALID);
        }
        assertThatThrownBy(() -> svc.setGender(andrea, null)).isInstanceOf(InvalidInputException.class);
        assertThat(p.avatarStateOf("25-09041").gender()).isNull();
    }

    @Test
    void facilitatorsAndAdvisersHaveAvatarsToo() {
        assertThat(svc.choose(frenzy, new AvatarViews.AvatarInput("neutral-01")).avatarId()).isEqualTo("neutral-01");
        assertThat(svc.setGender(adviser, new AvatarViews.GenderInput("MALE")).gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void theSystemAdministratorHasNoAvatar() {
        assertThatThrownBy(() -> svc.catalog(sysAdmin)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> svc.choose(sysAdmin, new AvatarViews.AvatarInput("male-01")))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> svc.setGender(sysAdmin, new AvatarViews.GenderInput("MALE")))
                .isInstanceOf(ForbiddenException.class);
        assertThat(p.avatarStateOf("ADM-002").avatarId()).isNull();
    }

    @Test
    void theAvatarNoticeIsSentOnceAtTheFirstLogin() {
        AvatarRows.AvatarState first = svc.onLogin(w.findById("25-09041").orElseThrow());
        assertThat(first.noticeSent()).isTrue();
        svc.onLogin(w.findById("25-09041").orElseThrow());
        svc.onLogin(w.findById("25-09041").orElseThrow());
        assertThat(avatarNotices("25-09041")).isEqualTo(1);
        assertThat(w.messagesFor("25-09041")).containsExactly(Messages.AVATAR_NOTICE);
    }

    @Test
    void facilitatorsAndAdvisersGetTheNoticeButNotTheSystemAdministrator() {
        svc.onLogin(w.findById("ADM-001").orElseThrow());
        svc.onLogin(w.findById("ADM-003").orElseThrow());
        AvatarRows.AvatarState admin = svc.onLogin(w.findById("ADM-002").orElseThrow());
        assertThat(avatarNotices("ADM-001")).isEqualTo(1);
        assertThat(avatarNotices("ADM-003")).isEqualTo(1);
        assertThat(avatarNotices("ADM-002")).isZero();
        assertThat(admin).isEqualTo(AvatarRows.AvatarState.NONE);
    }

    @Test
    void loginReturnsTheSavedAvatarAndGender() {
        svc.setGender(andrea, new AvatarViews.GenderInput("FEMALE"));
        svc.choose(andrea, new AvatarViews.AvatarInput("female-02"));
        AvatarRows.AvatarState state = svc.onLogin(w.findById("25-09041").orElseThrow());
        assertThat(state.gender()).isEqualTo(Gender.FEMALE);
        assertThat(state.avatarId()).isEqualTo("female-02");
    }
}
