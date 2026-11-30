package edu.bsu.worgit.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class CertificateTest {

    @Test
    void participationWordingFollowsP22() {
        Certificate c = Certificate.of(CertificateType.PARTICIPATION, "CERT-0002", "23-10457", "Alex Rivera",
                UUID.randomUUID(), "Media Workshop", "Campus Media Network", LocalDate.of(2026, 4, 30));
        assertThat(c.getTitle()).isEqualTo("Certificate of Participation");
        assertThat(c.getCertificateText()).isEqualTo("attended Media Workshop, organized by Campus Media Network");
        assertThat(c.getRoleLine()).isNull();
        assertThat(c.getShortType()).isEqualTo("Participation");
    }

    @Test
    void organizerGetsTheAppreciationWordingOfP23() {
        Certificate c = Certificate.of(CertificateType.ORGANIZER, "CERT-0001", "23-10457", "Alex Rivera",
                UUID.randomUUID(), "Hackathon 2026", "Developers Guild", LocalDate.of(2026, 3, 14));
        assertThat(c.getTitle()).isEqualTo("Certificate of Appreciation");
        assertThat(c.getCertificateText()).isEqualTo("for serving as Organizer of Hackathon 2026, Developers Guild");
        assertThat(c.getRoleLine()).isEqualTo("Role: Event Organizer");
        assertThat(c.getShortType()).isEqualTo("Appreciation");
    }

    @Test
    void typeFollowsTheRole() {
        assertThat(CertificateType.forRole(EventRole.ORGANIZER)).isEqualTo(CertificateType.ORGANIZER);
        assertThat(CertificateType.forRole(EventRole.ATTENDEE)).isEqualTo(CertificateType.PARTICIPATION);
    }

    @Test
    void notEligibleMessageIsTheSpecText() {
        assertThat(Messages.notEligible("Sam Perez"))
                .isEqualTo("Sam Perez has no recorded attendance, so no certificate was created.");
    }
}
