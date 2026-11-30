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
import edu.bsu.worgit.exception.InvalidInputException;
import edu.bsu.worgit.exception.NotFoundException;
import edu.bsu.worgit.support.FakeEvents;
import edu.bsu.worgit.support.FakePeople;
import edu.bsu.worgit.support.FakeWorld;
import edu.bsu.worgit.support.TestClock;

class EventServiceTest {

    // TestClock: Tuesday 2026-11-24 in Asia/Manila
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 24);

    private FakeWorld w;
    private FakeEvents e;
    private EventService svc;
    private CertificateService certs;
    private UUID guild;
    private UUID media;
    private AuthenticatedUser frenzy;
    private AuthenticatedUser charles;
    private AuthenticatedUser adviser;
    private AuthenticatedUser alex;

    @BeforeEach
    void setUp() {
        w = new FakeWorld();
        FakePeople p = new FakePeople(w);
        e = new FakeEvents(w, p);
        guild = w.addOrg("Developers Guild", "Technology", false, "0");
        media = w.addOrg("Campus Media Network", "Communication", false, "0");
        alex = p.student("23-10457", "Alex", true, "Technology");
        p.student("23-20001", "Sam", true, "Technology");
        p.student("23-30001", "Mika", true, "Design");
        w.addMember(guild, "23-10457", TODAY);
        w.addMember(guild, "23-20001", TODAY);
        w.addMember(media, "23-30001", TODAY);
        frenzy = w.addStaff("ADM-001", Role.ORGANIZATION_FACILITATOR, guild);
        charles = w.addStaff("ADM-002", Role.SYSTEM_ADMINISTRATOR);
        adviser = w.addStaff("ADM-003", Role.FACULTY_ADVISER, guild);
        TestClock clock = new TestClock();
        svc = new EventService(e, w, w, e, w, w, clock);
        certs = new CertificateService(e, e, svc, clock);
    }

    private UUID event(String title, LocalDate date) {
        return svc.create(frenzy, new EventViews.EventInput(guild, title, date, "Short description"));
    }

    @Test
    void facilitatorCreatesEventsForOwnOrganizationsOnly() {
        UUID id = event("Hackathon 2026", LocalDate.of(2026, 3, 12));
        assertThat(svc.list(frenzy, null)).extracting(r -> r.title()).containsExactly("Hackathon 2026");
        assertThatThrownBy(() -> svc.create(frenzy, new EventViews.EventInput(media, "X", TODAY, "")))
                .isInstanceOf(ForbiddenException.class);
        assertThat(svc.detail(charles, id).organizationName()).isEqualTo("Developers Guild");
    }

    @Test
    void advisersAndStudentsHaveNoEvents() {
        UUID id = event("Hackathon 2026", TODAY);
        assertThatThrownBy(() -> svc.list(adviser, null)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> svc.detail(adviser, id)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> svc.list(alex, null)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void formValidation() {
        assertThatThrownBy(() -> svc.create(frenzy, new EventViews.EventInput(guild, "  ", TODAY, "")))
                .isInstanceOf(InvalidInputException.class).hasMessage("Title is required.");
        assertThatThrownBy(() -> svc.create(frenzy, new EventViews.EventInput(guild, "T", null, "")))
                .isInstanceOf(InvalidInputException.class).hasMessage("Date is required.");
        assertThatThrownBy(() -> svc.create(frenzy, new EventViews.EventInput(guild, "x".repeat(251), TODAY, "")))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> svc.create(frenzy, new EventViews.EventInput(guild, "T", TODAY, "x".repeat(251))))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    void onlyMembersOfTheOrganizationCanBeAddedAndOnlyOnce() {
        UUID id = event("Hackathon 2026", TODAY);
        assertThat(svc.detail(frenzy, id).addableMembers()).extracting(m -> m.studentId())
                .containsExactly("23-10457", "23-20001");
        EventViews.EventDetail d = svc.addParticipant(frenzy, id, new EventViews.ParticipantInput("23-10457", EventRole.ORGANIZER));
        assertThat(d.participants()).extracting(p -> p.role()).containsExactly(EventRole.ORGANIZER);
        assertThat(d.addableMembers()).extracting(m -> m.studentId()).containsExactly("23-20001");
        assertThat(svc.addParticipant(frenzy, id, new EventViews.ParticipantInput("23-20001", null))
                .participants().get(1).role()).isEqualTo(EventRole.ATTENDEE);
        assertThatThrownBy(() -> svc.addParticipant(frenzy, id, new EventViews.ParticipantInput("23-10457", null)))
                .isInstanceOf(InvalidInputException.class).hasMessage("Alex Fullname is already a participant.");
        assertThatThrownBy(() -> svc.addParticipant(frenzy, id, new EventViews.ParticipantInput("23-30001", null)))
                .isInstanceOf(InvalidInputException.class)
                .hasMessage("Mika Fullname is not a member of Developers Guild.");
    }

    @Test
    void savingAttendanceAwardsMilestonesOnceWithTheV2Notification() {
        for (int i = 1; i <= 5; i++) {
            UUID id = event("Event " + i, TODAY.minusDays(i));
            svc.addParticipant(frenzy, id, new EventViews.ParticipantInput("23-10457", null));
            svc.saveAttendance(frenzy, id, new EventViews.AttendanceInput(
                    List.of(new EventViews.AttendanceEntry("23-10457", true))));
        }
        assertThat(w.messagesFor("23-10457"))
                .containsExactly("Achievement unlocked: First Event", "Achievement unlocked: 5 Events Attended");
        assertThat(w.notifications().get(0).type()).isEqualTo(NotificationType.ACHIEVEMENT);
        assertThat(e.achievementCount("23-10457")).isEqualTo(2);

        // un-marking and marking again does not award twice; achievements are never taken back
        UUID first = svc.list(frenzy, null).get(0).eventId();
        svc.saveAttendance(frenzy, first, new EventViews.AttendanceInput(List.of(new EventViews.AttendanceEntry("23-10457", false))));
        svc.saveAttendance(frenzy, first, new EventViews.AttendanceInput(List.of(new EventViews.AttendanceEntry("23-10457", true))));
        assertThat(w.messagesFor("23-10457")).hasSize(2);
        assertThat(e.achievementCount("23-10457")).isEqualTo(2);
    }

    @Test
    void attendanceOnlyForParticipantsAndNeverBackToNoAfterACertificate() {
        UUID id = event("Hackathon 2026", TODAY);
        svc.addParticipant(frenzy, id, new EventViews.ParticipantInput("23-10457", null));
        assertThatThrownBy(() -> svc.saveAttendance(frenzy, id, new EventViews.AttendanceInput(
                List.of(new EventViews.AttendanceEntry("23-20001", true)))))
                .isInstanceOf(InvalidInputException.class)
                .hasMessage("Sam Fullname is not a participant of this event.");
        svc.saveAttendance(frenzy, id, new EventViews.AttendanceInput(List.of(new EventViews.AttendanceEntry("23-10457", true))));
        certs.generateFor(frenzy, id, "23-10457");
        assertThatThrownBy(() -> svc.saveAttendance(frenzy, id, new EventViews.AttendanceInput(
                List.of(new EventViews.AttendanceEntry("23-10457", false)))))
                .isInstanceOf(InvalidInputException.class)
                .hasMessage("Alex Fullname already has a certificate for this event, so this cannot be changed.");
        assertThatThrownBy(() -> svc.removeParticipant(frenzy, id, "23-10457"))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    void removingAParticipantWithoutACertificate() {
        UUID id = event("Hackathon 2026", TODAY);
        svc.addParticipant(frenzy, id, new EventViews.ParticipantInput("23-20001", null));
        assertThat(svc.removeParticipant(frenzy, id, "23-20001").participants()).isEmpty();
        assertThatThrownBy(() -> svc.removeParticipant(frenzy, id, "23-20001")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void deleteIsAllowedUpToThreeDaysBeforeTheEvent() {
        UUID ok = event("In three days", TODAY.plusDays(3));
        UUID late = event("In two days", TODAY.plusDays(2));
        UUID past = event("Last week", TODAY.minusDays(7));
        assertThat(svc.detail(frenzy, ok).canDelete()).isTrue();
        assertThat(svc.detail(frenzy, ok).deleteUntil()).isEqualTo(TODAY);
        assertThat(svc.detail(frenzy, late).canDelete()).isFalse();
        svc.delete(frenzy, ok);
        assertThatThrownBy(() -> svc.detail(frenzy, ok)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> svc.delete(frenzy, late))
                .isInstanceOf(InvalidInputException.class)
                .hasMessage("Events can only be deleted up to 3 days before their date.");
        assertThatThrownBy(() -> svc.delete(frenzy, past)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void anEventWithCertificatesIsNeverDeleted() {
        UUID id = event("Far away", TODAY.plusDays(30));
        svc.addParticipant(frenzy, id, new EventViews.ParticipantInput("23-10457", null));
        svc.saveAttendance(frenzy, id, new EventViews.AttendanceInput(List.of(new EventViews.AttendanceEntry("23-10457", true))));
        certs.generateFor(frenzy, id, "23-10457");
        assertThatThrownBy(() -> svc.delete(frenzy, id))
                .isInstanceOf(InvalidInputException.class)
                .hasMessage("Cannot delete Far away: 1 issued certificate would be deleted.");
    }
}
