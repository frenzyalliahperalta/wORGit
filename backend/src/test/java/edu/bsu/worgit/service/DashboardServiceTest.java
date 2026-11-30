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
import edu.bsu.worgit.support.FakeEvents;
import edu.bsu.worgit.support.FakePeople;
import edu.bsu.worgit.support.FakeWorld;
import edu.bsu.worgit.support.TestClock;

class DashboardServiceTest {

    // Tuesday 2026-11-24: this week is Monday 23 to Sunday 29 November
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 24);

    private FakeWorld w;
    private DashboardService svc;
    private EventService events;
    private UUID guild;
    private UUID media;
    private UUID green;
    private AuthenticatedUser charles;
    private AuthenticatedUser frenzy;
    private AuthenticatedUser adviser;

    @BeforeEach
    void setUp() {
        w = new FakeWorld();
        FakePeople p = new FakePeople(w);
        FakeEvents e = new FakeEvents(w, p);
        guild = w.addOrg("Developers Guild", "Technology", false, "100");
        media = w.addOrg("Campus Media Network", "Communication", true, "0");
        green = w.addOrg("Green Action", "Advocacy", false, "0");
        p.student("23-10457", "Alex", true, "Technology");
        p.student("23-20001", "Sam", true, "Technology");
        charles = w.addStaff("ADM-002", Role.SYSTEM_ADMINISTRATOR);
        frenzy = w.addStaff("ADM-001", Role.ORGANIZATION_FACILITATOR, guild, media);
        adviser = w.addStaff("ADM-003", Role.FACULTY_ADVISER, guild);
        TestClock clock = new TestClock();
        MembershipService ms = new MembershipService(w, w, w, w, w, w, clock);
        ms.join(AuthenticatedUser.from(w.findById("23-10457").orElseThrow()), guild);   // + unpaid fee 100
        ms.join(AuthenticatedUser.from(w.findById("23-20001").orElseThrow()), guild);   // + unpaid fee 100
        ms.apply(AuthenticatedUser.from(w.findById("23-10457").orElseThrow()), media);  // pending
        events = new EventService(e, w, w, e, w, w, clock);
        events.create(charles, new EventViews.EventInput(guild, "Monday", LocalDate.of(2026, 11, 23), ""));
        events.create(charles, new EventViews.EventInput(guild, "Sunday", LocalDate.of(2026, 11, 29), ""));
        events.create(charles, new EventViews.EventInput(guild, "Next Monday", LocalDate.of(2026, 11, 30), ""));
        events.create(charles, new EventViews.EventInput(green, "Green this week", TODAY, ""));
        svc = new DashboardService(e, clock);
    }

    @Test
    void systemAdministratorSeesCampusTotalsAndNeedsAttention() {
        EventViews.AdminDashboard d = svc.dashboard(charles, null);
        assertThat(d.scope()).isEqualTo("ALL");
        assertThat(d.totals().students()).isEqualTo(2);
        assertThat(d.totals().organizations()).isEqualTo(3);
        assertThat(d.needsAttention().pendingApplications()).isEqualTo(1);
        assertThat(d.needsAttention().unpaidFees()).isEqualTo(2);
        assertThat(d.needsAttention().eventsThisWeek()).isEqualTo(3);
        assertThat(d.membersPerOrganization()).extracting(c -> c.name())
                .containsExactly("Developers Guild", "Campus Media Network", "Green Action");
    }

    @Test
    void facilitatorPicksOneOfTheirOrganizationsFirstByNameByDefault() {
        EventViews.AdminDashboard d = svc.dashboard(frenzy, null);
        assertThat(d.scope()).isEqualTo("MANAGED");
        assertThat(d.organizations()).extracting(o -> o.name()).containsExactly("Campus Media Network", "Developers Guild");
        assertThat(d.selectedOrgId()).isEqualTo(media);
        assertThat(d.tiles().pendingApplications()).isEqualTo(1);
        assertThat(d.totals()).isNull();

        EventViews.OrgTiles guildTiles = svc.dashboard(frenzy, guild).tiles();
        assertThat(guildTiles.members()).isEqualTo(2);
        assertThat(guildTiles.unpaidFees()).isEqualTo(2);
        assertThat(guildTiles.eventsThisWeek()).isEqualTo(2);
        assertThat(d.readOnly()).isFalse();
    }

    @Test
    void outOfScopeOrganizationIsRefusedAndAdvisersAreReadOnly() {
        assertThatThrownBy(() -> svc.dashboard(frenzy, green)).isInstanceOf(ForbiddenException.class);
        EventViews.AdminDashboard d = svc.dashboard(adviser, null);
        assertThat(d.readOnly()).isTrue();
        assertThat(d.selectedOrgId()).isEqualTo(guild);
    }

    @Test
    void staffWithoutOrganizationsGetAnEmptyDashboard() {
        EventViews.AdminDashboard d = svc.dashboard(w.addStaff("ADM-004", Role.FACULTY_ADVISER), null);
        assertThat(d.organizations()).isEmpty();
        assertThat(d.tiles()).isNull();
    }

    @Test
    void studentsHaveNoAdminDashboard() {
        assertThatThrownBy(() -> svc.dashboard(AuthenticatedUser.from(w.findById("23-10457").orElseThrow()), null))
                .isInstanceOf(ForbiddenException.class);
    }
}
