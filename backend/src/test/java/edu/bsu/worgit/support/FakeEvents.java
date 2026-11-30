package edu.bsu.worgit.support;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;

import edu.bsu.worgit.domain.ApplicationStatus;
import edu.bsu.worgit.domain.CertificateType;
import edu.bsu.worgit.domain.EventRole;
import edu.bsu.worgit.domain.EventRows;
import edu.bsu.worgit.domain.PaymentStatus;
import edu.bsu.worgit.domain.UserAccount;
import edu.bsu.worgit.repository.AchievementRepository;
import edu.bsu.worgit.repository.CertificateRepository;
import edu.bsu.worgit.repository.EventAdminRepository;
import edu.bsu.worgit.repository.StatsRepository;

/** In-memory events, participants, certificates, achievements and statistics for slice 1D service tests. */
public class FakeEvents implements EventAdminRepository, CertificateRepository, AchievementRepository, StatsRepository {

    private record Ev(UUID id, UUID orgId, String title, LocalDate date, String description) {}

    private static final class Part {
        EventRole role;
        boolean attended;
    }

    private record Cert(String id, String studentId, UUID eventId, String eventTitle, CertificateType type,
                        LocalDate issued) {}

    private final FakeWorld world;
    private final FakePeople people;
    private final Map<UUID, Ev> events = new LinkedHashMap<>();
    private final Map<UUID, Map<String, Part>> parts = new LinkedHashMap<>();
    private final List<Cert> certs = new ArrayList<>();
    private final List<String[]> achievements = new ArrayList<>();   // studentId, title, date
    private int nextCert = 1;

    public FakeEvents(FakeWorld world, FakePeople people) {
        this.world = world;
        this.people = people;
    }

    // ---------- helpers ----------

    private String orgName(UUID orgId) {
        return world.findOrganization(orgId).orElseThrow().name();
    }

    private String fullName(String id) {
        return world.findById(id).map(UserAccount::fullName).orElse(id);
    }

    private Optional<Cert> certOf(UUID eventId, String studentId) {
        return certs.stream().filter(c -> c.eventId().equals(eventId) && c.studentId().equals(studentId)).findFirst();
    }

    private EventRows.CertificateRow row(Cert c) {
        UUID orgId = events.get(c.eventId()).orgId();
        return new EventRows.CertificateRow(c.id(), c.studentId(), fullName(c.studentId()), c.eventId(), c.eventTitle(),
                orgId, orgName(orgId), c.issued(), c.type());
    }

    public int achievementCount(String studentId) {
        return (int) achievements.stream().filter(a -> a[0].equals(studentId)).count();
    }

    // ---------- EventAdminRepository ----------

    @Override
    public List<EventRows.EventListRow> listEvents(Set<UUID> scope, UUID orgFilter) {
        return events.values().stream()
                .filter(e -> scope == null || scope.contains(e.orgId()))
                .filter(e -> orgFilter == null || orgFilter.equals(e.orgId()))
                .sorted(Comparator.comparing(Ev::date).reversed().thenComparing(Ev::title))
                .map(e -> new EventRows.EventListRow(e.id(), e.title(), e.orgId(), orgName(e.orgId()), e.date(),
                        parts.get(e.id()).size(),
                        (int) certs.stream().filter(c -> c.eventId().equals(e.id())).count()))
                .toList();
    }

    @Override
    public Optional<EventRows.EventInfo> findEvent(UUID eventId) {
        Ev e = events.get(eventId);
        return e == null ? Optional.empty()
                : Optional.of(new EventRows.EventInfo(e.id(), e.title(), e.orgId(), orgName(e.orgId()), e.date(),
                        e.description()));
    }

    @Override
    public UUID insertEvent(UUID orgId, String title, LocalDate eventDate, String description) {
        UUID id = UUID.randomUUID();
        events.put(id, new Ev(id, orgId, title, eventDate, description));
        parts.put(id, new LinkedHashMap<>());
        return id;
    }

    @Override
    public void deleteEvent(UUID eventId) {
        events.remove(eventId);
        parts.remove(eventId);
        certs.removeIf(c -> c.eventId().equals(eventId));
    }

    @Override
    public List<EventRows.Participant> participants(UUID eventId) {
        return parts.get(eventId).entrySet().stream()
                .map(e -> {
                    Optional<Cert> c = certOf(eventId, e.getKey());
                    return new EventRows.Participant(e.getKey(), fullName(e.getKey()), e.getValue().role,
                            e.getValue().attended, c.map(Cert::id).orElse(null), c.map(Cert::type).orElse(null));
                })
                .sorted(Comparator.comparing(EventRows.Participant::fullName))
                .toList();
    }

    @Override
    public void addParticipant(UUID eventId, String studentId, EventRole role) {
        if (parts.get(eventId).containsKey(studentId)) {
            throw new DuplicateKeyException("event_participations_pkey");
        }
        Part p = new Part();
        p.role = role;
        parts.get(eventId).put(studentId, p);
    }

    @Override
    public boolean removeParticipant(UUID eventId, String studentId) {
        return parts.get(eventId).remove(studentId) != null;
    }

    @Override
    public void setAttended(UUID eventId, String studentId, boolean attended) {
        parts.get(eventId).get(studentId).attended = attended;
    }

    @Override
    public int attendedEventCount(String studentId) {
        return (int) parts.values().stream().filter(m -> m.containsKey(studentId) && m.get(studentId).attended).count();
    }

    @Override
    public List<EventRows.JoinedEvent> joinedEvents(String studentId) {
        return events.values().stream()
                .filter(e -> parts.get(e.id()).containsKey(studentId))
                .sorted(Comparator.comparing(Ev::date).reversed())
                .map(e -> {
                    Part p = parts.get(e.id()).get(studentId);
                    return new EventRows.JoinedEvent(e.id(), e.title(), orgName(e.orgId()), e.date(), p.role, p.attended);
                })
                .toList();
    }

    @Override
    public List<EventRows.UpcomingEvent> upcomingEventsOfMember(String studentId, LocalDate from, int limit) {
        Set<UUID> mine = world.memberOrgIds(studentId);
        return events.values().stream()
                .filter(e -> mine.contains(e.orgId()) && !e.date().isBefore(from))
                .sorted(Comparator.comparing(Ev::date).thenComparing(Ev::title))
                .limit(limit)
                .map(e -> new EventRows.UpcomingEvent(e.id(), e.title(), e.orgId(), orgName(e.orgId()), e.date()))
                .toList();
    }

    // ---------- CertificateRepository ----------

    @Override
    public Optional<EventRows.CertificateRow> findCertificate(String certificateId) {
        return certs.stream().filter(c -> c.id().equals(certificateId)).findFirst().map(this::row);
    }

    @Override
    public String insertCertificate(String studentId, UUID eventId, String eventTitle, CertificateType type,
                                    LocalDate issued) {
        if (certOf(eventId, studentId).isPresent()) {
            throw new DuplicateKeyException("certificates_student_id_event_id_key");
        }
        String id = String.format("CERT-%04d", nextCert++);
        certs.add(new Cert(id, studentId, eventId, eventTitle, type, issued));
        return id;
    }

    @Override
    public List<EventRows.CertificateRow> certificatesOf(String studentId) {
        return certs.stream().filter(c -> c.studentId().equals(studentId))
                .sorted(Comparator.comparing(Cert::id).reversed()).map(this::row).toList();
    }

    @Override
    public int certificateCount(UUID eventId) {
        return (int) certs.stream().filter(c -> c.eventId().equals(eventId)).count();
    }

    // ---------- AchievementRepository ----------

    @Override
    public List<EventRows.EarnedAchievement> achievementsOf(String studentId) {
        return achievements.stream().filter(a -> a[0].equals(studentId))
                .map(a -> new EventRows.EarnedAchievement(a[1], LocalDate.parse(a[2]))).toList();
    }

    @Override
    public boolean insertAchievement(String studentId, String title, LocalDate dateEarned) {
        if (achievements.stream().anyMatch(a -> a[0].equals(studentId) && a[1].equals(title))) {
            return false;
        }
        achievements.add(new String[] { studentId, title, dateEarned.toString() });
        return true;
    }

    // ---------- StatsRepository ----------

    @Override
    public EventRows.StudentStats studentStats(String studentId, LocalDate upTo) {
        int joined = 0;
        int attended = 0;
        for (Ev e : events.values()) {
            Part p = parts.get(e.id()).get(studentId);
            if (p != null && !e.date().isAfter(upTo)) {
                joined++;
                if (p.attended) {
                    attended++;
                }
            }
        }
        return new EventRows.StudentStats(world.memberOrgIds(studentId).size(), people.messagesSentBy(studentId),
                people.connectionCount(studentId), joined, attended);
    }

    @Override
    public List<EventRows.DailyActivity> dailyActivity(String studentId, LocalDate from, LocalDate to, ZoneId zone) {
        List<EventRows.DailyActivity> days = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            days.add(new EventRows.DailyActivity(d, world.orgsJoinedOn(studentId, d),
                    people.messagesSentOn(studentId, d, zone), people.connectionsOn(studentId, d, zone)));
        }
        return days;
    }

    @Override
    public EventRows.CampusTotals campusTotals() {
        return new EventRows.CampusTotals(people.studentIds().size(), world.searchOrganizations(null, null, null).size(),
                people.messageCount(), people.connectionCount());
    }

    @Override
    public List<EventRows.OrgCount> membersPerOrganization(Set<UUID> scope) {
        return world.searchOrganizations(null, null, scope).stream()
                .map(o -> new EventRows.OrgCount(o.orgId(), o.name(), o.memberCount()))
                .sorted(Comparator.comparingInt(EventRows.OrgCount::members).reversed()
                        .thenComparing(EventRows.OrgCount::name))
                .toList();
    }

    @Override
    public int pendingApplications(Set<UUID> scope) {
        return world.listApplications(ApplicationStatus.PENDING, scope, null).size();
    }

    @Override
    public int unpaidFees(Set<UUID> scope) {
        return (int) world.listPayments(scope, null).stream().filter(p -> p.status() == PaymentStatus.UNPAID).count();
    }

    @Override
    public int eventsBetween(Set<UUID> scope, LocalDate from, LocalDate to) {
        return (int) events.values().stream()
                .filter(e -> scope == null || scope.contains(e.orgId()))
                .filter(e -> !e.date().isBefore(from) && !e.date().isAfter(to))
                .count();
    }

    @Override
    public List<EventRows.StudentRef> searchStudents(String text, Set<UUID> scope, int limit) {
        String q = text.toLowerCase(Locale.ROOT);
        return people.studentIds().stream()
                .map(id -> world.findById(id).orElseThrow())
                .filter(a -> a.fullName().toLowerCase(Locale.ROOT).contains(q)
                        || a.displayName().toLowerCase(Locale.ROOT).contains(q)
                        || a.userId().toLowerCase(Locale.ROOT).contains(q))
                .filter(a -> scope == null || isMemberOfAny(a.userId(), scope))
                .sorted(Comparator.comparing(UserAccount::fullName))
                .limit(limit)
                .map(a -> new EventRows.StudentRef(a.userId(), a.fullName(), a.displayName()))
                .toList();
    }

    @Override
    public boolean isMemberOfAny(String studentId, Set<UUID> orgIds) {
        return orgIds != null && world.memberOrgIds(studentId).stream().anyMatch(orgIds::contains);
    }
}
