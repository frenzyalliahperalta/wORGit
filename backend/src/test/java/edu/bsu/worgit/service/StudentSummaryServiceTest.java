package edu.bsu.worgit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.bsu.worgit.domain.AuthenticatedUser;
import edu.bsu.worgit.domain.Role;
import edu.bsu.worgit.exception.ForbiddenException;
import edu.bsu.worgit.exception.NotFoundException;
import edu.bsu.worgit.support.FakeEvents;
import edu.bsu.worgit.support.FakePeople;
import edu.bsu.worgit.support.FakeWorld;
import edu.bsu.worgit.support.TestClock;

class StudentSummaryServiceTest {

    private FakeWorld w;
    private StudentSummaryService svc;
    private AuthenticatedUser charles;
    private AuthenticatedUser adviser;
    private AuthenticatedUser frenzy;

    @BeforeEach
    void setUp() {
        w = new FakeWorld();
        FakePeople p = new FakePeople(w);
        FakeEvents e = new FakeEvents(w, p);
        UUID guild = w.addOrg("Developers Guild", "Technology", false, "0");
        UUID media = w.addOrg("Campus Media Network", "Communication", false, "0");
        p.student("23-10457", "Alex", true, "Technology", "Design");
        p.student("23-20001", "Sam", true, "Advocacy");
        w.addMember(guild, "23-10457", LocalDate.of(2026, 11, 1));
        w.addMember(media, "23-20001", LocalDate.of(2026, 11, 1));
        charles = w.addStaff("ADM-002", Role.SYSTEM_ADMINISTRATOR);
        adviser = w.addStaff("ADM-003", Role.FACULTY_ADVISER, guild);
        frenzy = w.addStaff("ADM-001", Role.ORGANIZATION_FACILITATOR, guild);
        svc = new StudentSummaryService(e, p, new TestClock());
    }

    @Test
    void systemAdministratorFindsEveryStudentByNameOrId() {
        assertThat(svc.search(charles, "alex")).extracting(s -> s.studentId()).containsExactly("23-10457");
        assertThat(svc.search(charles, "23-")).hasSize(2);
        assertThat(svc.search(charles, "   ")).isEmpty();
    }

    @Test
    void adviserOnlyFindsAndOpensStudentsOfTheirOrganizations() {
        assertThat(svc.search(adviser, "23-")).extracting(s -> s.studentId()).containsExactly("23-10457");
        EventViews.StudentSummary s = svc.summary(adviser, "23-10457");
        assertThat(s.fullName()).isEqualTo("Alex Fullname");
        assertThat(s.interests()).containsExactly("Design", "Technology");
        assertThat(s.stats().organizations()).isEqualTo(1);
        assertThat(s.stats().participationRate()).isNull();
        assertThatThrownBy(() -> svc.summary(adviser, "23-20001")).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void facilitatorHasNoSearchPageButOpensSummariesOfOwnMembers() {
        assertThatThrownBy(() -> svc.search(frenzy, "alex")).isInstanceOf(ForbiddenException.class);
        assertThat(svc.summary(frenzy, "23-10457").studentId()).isEqualTo("23-10457");
        assertThatThrownBy(() -> svc.summary(frenzy, "23-20001")).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void unknownStudentIsNotFound() {
        assertThatThrownBy(() -> svc.summary(charles, "99-99999")).isInstanceOf(NotFoundException.class);
    }
}
