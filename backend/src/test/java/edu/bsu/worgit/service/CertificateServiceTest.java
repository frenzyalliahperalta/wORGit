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
import edu.bsu.worgit.domain.Role;
import edu.bsu.worgit.exception.CertificateNotEligibleException;
import edu.bsu.worgit.exception.ForbiddenException;
import edu.bsu.worgit.exception.NotFoundException;
import edu.bsu.worgit.support.FakeEvents;
import edu.bsu.worgit.support.FakePeople;
import edu.bsu.worgit.support.FakeWorld;
import edu.bsu.worgit.support.TestClock;

class CertificateServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 24);

    private FakeWorld w;
    private EventService events;
    private CertificateService svc;
    private AuthenticatedUser frenzy;
    private AuthenticatedUser alex;
    private AuthenticatedUser sam;
    private UUID hackathon;

    @BeforeEach
    void setUp() {
        w = new FakeWorld();
        FakePeople p = new FakePeople(w);
        FakeEvents e = new FakeEvents(w, p);
        UUID guild = w.addOrg("Developers Guild", "Technology", false, "0");
        alex = p.student("23-10457", "Alex", true, "Technology");
        sam = p.student("23-20001", "Sam", true, "Technology");
        p.student("23-30001", "Mika", true, "Technology");
        for (String id : List.of("23-10457", "23-20001", "23-30001")) {
            w.addMember(guild, id, TODAY);
        }
        frenzy = w.addStaff("ADM-001", Role.ORGANIZATION_FACILITATOR, guild);
        TestClock clock = new TestClock();
        events = new EventService(e, w, w, e, w, w, clock);
        svc = new CertificateService(e, e, events, clock);
        hackathon = events.create(frenzy, new EventViews.EventInput(guild, "Hackathon 2026", LocalDate.of(2026, 3, 12), ""));
        events.addParticipant(frenzy, hackathon, new EventViews.ParticipantInput("23-10457", EventRole.ORGANIZER));
        events.addParticipant(frenzy, hackathon, new EventViews.ParticipantInput("23-20001", EventRole.ATTENDEE));
        events.addParticipant(frenzy, hackathon, new EventViews.ParticipantInput("23-30001", EventRole.ATTENDEE));
        events.saveAttendance(frenzy, hackathon, new EventViews.AttendanceInput(List.of(
                new EventViews.AttendanceEntry("23-10457", true), new EventViews.AttendanceEntry("23-30001", true))));
    }

    @Test
    void organizerGetsAnAppreciationCertificateWithTheSpecText() {
        EventViews.CertificateView c = svc.generateFor(frenzy, hackathon, "23-10457");
        assertThat(c.certificateId()).isEqualTo("CERT-0001");
        assertThat(c.title()).isEqualTo("Certificate of Appreciation");
        assertThat(c.text()).isEqualTo("for serving as Organizer of Hackathon 2026, Developers Guild");
        assertThat(c.roleLine()).isEqualTo("Role: Event Organizer");
        assertThat(c.dateIssued()).isEqualTo(TODAY);
    }

    @Test
    void absentParticipantsAreNotEligibleWithTheSpecMessage() {
        assertThatThrownBy(() -> svc.generateFor(frenzy, hackathon, "23-20001"))
                .isInstanceOf(CertificateNotEligibleException.class)
                .hasMessage("Sam Fullname has no recorded attendance, so no certificate was created.");
    }

    @Test
    void generatingTwiceReturnsTheSameCertificate() {
        String first = svc.generateFor(frenzy, hackathon, "23-10457").certificateId();
        assertThat(svc.generateFor(frenzy, hackathon, "23-10457").certificateId()).isEqualTo(first);
    }

    @Test
    void generateForAllCoversAttendeesAndNamesTheAbsent() {
        svc.generateFor(frenzy, hackathon, "23-10457");
        EventViews.GenerationResult r = svc.generateForAll(frenzy, hackathon);
        assertThat(r.created()).extracting(c -> c.title()).containsExactly("Certificate of Participation");
        assertThat(r.created().get(0).text()).isEqualTo("attended Hackathon 2026, organized by Developers Guild");
        assertThat(r.alreadyIssued()).isEqualTo(1);
        assertThat(r.notEligible()).containsExactly("Sam Fullname");
        assertThat(events.detail(frenzy, hackathon).participants()).extracting(p -> p.certificateState())
                .containsExactly(EventViews.CertificateState.ISSUED, EventViews.CertificateState.ISSUED,
                        EventViews.CertificateState.NOT_ELIGIBLE);
    }

    @Test
    void studentsSeeOnlyTheirOwnCertificates() {
        String id = svc.generateFor(frenzy, hackathon, "23-10457").certificateId();
        assertThat(svc.get(alex, id).studentName()).isEqualTo("Alex Fullname");
        assertThatThrownBy(() -> svc.get(sam, id)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> svc.get(w.addStaff("ADM-009", Role.ORGANIZATION_FACILITATOR), id))
                .isInstanceOf(ForbiddenException.class);
        assertThat(svc.get(w.addStaff("ADM-002", Role.SYSTEM_ADMINISTRATOR), id).type()).isEqualTo("Appreciation");
    }
}
