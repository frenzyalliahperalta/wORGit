package edu.bsu.worgit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.bsu.worgit.domain.AuthenticatedUser;
import edu.bsu.worgit.domain.EventRole;
import edu.bsu.worgit.domain.NotificationType;
import edu.bsu.worgit.domain.Role;
import edu.bsu.worgit.exception.ForbiddenException;
import edu.bsu.worgit.support.FakeEvents;
import edu.bsu.worgit.support.FakePeople;
import edu.bsu.worgit.support.FakeWorld;
import edu.bsu.worgit.support.TestClock;

class ReportServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 24);

    private FakeWorld w;
    private FakePeople p;
    private FakeEvents e;
    private EventService events;
    private CertificateService certs;
    private ReportService svc;
    private AuthenticatedUser alex;
    private AuthenticatedUser frenzy;
    private UUID guild;
    private UUID media;

    @BeforeEach
    void setUp() {
        w = new FakeWorld();
        p = new FakePeople(w);
        e = new FakeEvents(w, p);
        guild = w.addOrg("Developers Guild", "Technology", false, "0");
        media = w.addOrg("Campus Media Network", "Communication", false, "0");
        w.addOrg("Green Action", "Advocacy", false, "0");
        alex = p.student("23-10457", "Alex", true, "Technology");
        p.student("23-20001", "Sam", true, "Technology");
        w.addMember(guild, "23-10457", TODAY);
        w.addMember(media, "23-10457", TODAY);
        w.addMember(guild, "23-20001", TODAY);
        frenzy = w.addStaff("ADM-001", Role.SYSTEM_ADMINISTRATOR);
        TestClock clock = new TestClock();
        events = new EventService(e, w, w, e, w, w, clock);
        certs = new CertificateService(e, e, events, clock);
        svc = new ReportService(e, e, e, e, w, w, w, p, clock);
    }

    private UUID eventWithAlex(String title, LocalDate date, EventRole role, boolean attended) {
        UUID id = events.create(frenzy, new EventViews.EventInput(guild, title, date, ""));
        events.addParticipant(frenzy, id, new EventViews.ParticipantInput("23-10457", role));
        if (attended) {
            events.saveAttendance(frenzy, id, new EventViews.AttendanceInput(
                    List.of(new EventViews.AttendanceEntry("23-10457", true))));
        }
        return id;
    }

    @Test
    void scoreFollowsTheSpecFormula() {
        for (int i = 0; i < 3; i++) {
            new ChatService(p, p, w, w).send(alex, p.lobbyId, new PeopleViews.NewMessage("hi " + i));
        }
        p.connectDirectly("23-10457", "23-20001");
        EventViews.Stats s = svc.report(alex).stats();
        assertThat(s.organizations()).isEqualTo(2);
        assertThat(s.messages()).isEqualTo(3);
        assertThat(s.peers()).isEqualTo(1);
        assertThat(s.score()).isEqualTo(2 * 10 + 3 * 2 + 1 * 5);
    }

    @Test
    void participationIsADashWithoutEventsAndIgnoresFutureEvents() {
        assertThat(svc.report(alex).stats().participationRate()).isNull();
        eventWithAlex("Past attended", TODAY.minusDays(10), EventRole.ATTENDEE, true);
        eventWithAlex("Past missed", TODAY.minusDays(5), EventRole.ATTENDEE, false);
        eventWithAlex("Future", TODAY.plusDays(5), EventRole.ATTENDEE, false);
        assertThat(svc.report(alex).stats().participationRate()).isEqualTo(50);
    }

    @Test
    void reportListsAchievementsEventsAndCertificates() {
        UUID hack = eventWithAlex("Hackathon 2026", LocalDate.of(2026, 3, 12), EventRole.ORGANIZER, true);
        eventWithAlex("Green Day Drive", LocalDate.of(2026, 10, 15), EventRole.ATTENDEE, false);
        certs.generateFor(frenzy, hack, "23-10457");
        EventViews.EngagementReport r = svc.report(alex);
        assertThat(r.fullName()).isEqualTo("Alex Fullname");
        assertThat(r.achievements()).extracting(a -> a.title())
                .containsExactly("First Event", "5 Events Attended", "10 Events Attended");
        assertThat(r.achievements()).extracting(a -> a.earned()).containsExactly(true, false, false);
        assertThat(r.achievements().get(0).dateEarned()).isEqualTo(TODAY);
        assertThat(r.events()).extracting(ev -> ev.title()).containsExactly("Green Day Drive", "Hackathon 2026");
        assertThat(r.certificates()).extracting(c -> c.type()).containsExactly("Appreciation");
    }

    @Test
    void dashboardHasLatestThreeUpdatesNextBadgeUpcomingEventsAndOrganizations() {
        for (int i = 1; i <= 4; i++) {
            w.insertNotification("23-10457", NotificationType.APPLICATION, "update " + i);
        }
        eventWithAlex("Past", TODAY.minusDays(1), EventRole.ATTENDEE, true);
        events.create(frenzy, new EventViews.EventInput(guild, "Soon", TODAY.plusDays(2), ""));
        events.create(frenzy, new EventViews.EventInput(media, "Today", TODAY, ""));
        UUID green = w.searchOrganizations("Green", null, null).get(0).orgId();
        events.create(frenzy, new EventViews.EventInput(green, "Not my org", TODAY.plusDays(1), ""));

        EventViews.StudentDashboard d = svc.dashboard(alex);
        assertThat(d.displayName()).isEqualTo("Alex");
        assertThat(d.updates()).extracting(u -> u.message())
                .containsExactly("Achievement unlocked: First Event", "update 4", "update 3");
        assertThat(d.unreadNotifications()).isEqualTo(5);
        assertThat(d.nextBadge().title()).isEqualTo("5 Events Attended");
        assertThat(d.nextBadge().progress()).isEqualTo("1 of 5 done");
        assertThat(d.upcomingEvents()).extracting(u -> u.title()).containsExactly("Today", "Soon");
        assertThat(d.myOrganizations()).extracting(o -> o.name()).containsExactly("Campus Media Network", "Developers Guild");
    }

    @Test
    void staffHaveNoStudentDashboard() {
        assertThatThrownBy(() -> svc.dashboard(frenzy)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void weeklyChartRunsMondayToSundayAndUsesTheScoreFormula() {
        for (int i = 0; i < 3; i++) {
            new ChatService(p, p, w, w).send(alex, p.lobbyId, new PeopleViews.NewMessage("hi " + i));
        }
        p.connectDirectly("23-10457", "23-20001");
        UUID older = w.addOrg("Old Club", "Arts", false, "0");
        w.addMember(older, "23-10457", TODAY.minusDays(4));   // last week: not in this week's chart

        EventViews.StudentDashboard d = svc.dashboard(alex);
        assertThat(d.week()).extracting(EventViews.WeekDay::day)
                .containsExactly("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun");
        assertThat(d.week().get(0).date()).isEqualTo(LocalDate.of(2026, 11, 23));
        assertThat(d.week().get(0).points()).isZero();
        EventViews.WeekDay tuesday = d.week().get(1);
        assertThat(tuesday.date()).isEqualTo(TODAY);
        assertThat(tuesday.organizations()).isEqualTo(2);
        assertThat(tuesday.messages()).isEqualTo(3);
        assertThat(tuesday.peers()).isEqualTo(1);
        assertThat(tuesday.points()).isEqualTo(2 * 10 + 3 * 2 + 5);
        assertThat(d.week().subList(2, 7).stream().filter(day -> day.points() != null).toList()).isEmpty();
        assertThat(d.weekPoints()).isEqualTo(31);
        // everything except the old membership happened this week, so the week adds up to the score minus 10
        assertThat(d.stats().score() - d.weekPoints()).isEqualTo(10);
    }
}
