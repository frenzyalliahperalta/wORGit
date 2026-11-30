package edu.bsu.worgit.support;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;

import edu.bsu.worgit.domain.AuthenticatedUser;
import edu.bsu.worgit.domain.AvatarGroup;
import edu.bsu.worgit.domain.AvatarRows;
import edu.bsu.worgit.domain.Gender;
import edu.bsu.worgit.domain.PeopleRows;
import edu.bsu.worgit.domain.Role;
import edu.bsu.worgit.domain.RoomType;
import edu.bsu.worgit.domain.UserAccount;
import edu.bsu.worgit.repository.AvatarRepository;
import edu.bsu.worgit.repository.ChatRepository;
import edu.bsu.worgit.repository.PeerRepository;
import edu.bsu.worgit.repository.ProfileRepository;

/**
 * In-memory profiles, peer connections, chat and avatars for the service tests. Accounts, organizations,
 * memberships and notifications live in the FakeWorld it is built on.
 */
public class FakePeople implements ProfileRepository, PeerRepository, ChatRepository, AvatarRepository {

    /** When the fake records a connection: the TestClock's start (Tuesday 2026-11-24, 10:00 in Manila). */
    public static final Instant CONNECTED_AT = Instant.parse("2026-11-24T02:00:00Z");

    private static final class Student {
        String bio = "";
        boolean visible;
        Set<String> interests = new LinkedHashSet<>();
    }

    private final FakeWorld world;
    private final Map<String, Student> students = new HashMap<>();
    private final Map<UUID, PeopleRows.Room> rooms = new LinkedHashMap<>();
    private final List<String[]> connections = new ArrayList<>();
    private final List<Instant> connectedAt = new ArrayList<>();
    private final Map<String, AvatarRows.AvatarState> avatarStates = new HashMap<>();
    private final Map<String, AvatarRows.AvatarOption> avatarOptions = new LinkedHashMap<>();
    private final List<PeopleRows.ChatMessage> messages = new ArrayList<>();
    private long nextMessageId = 1;
    public final UUID lobbyId;

    public FakePeople(FakeWorld world) {
        this.world = world;
        lobbyId = addRoom(new PeopleRows.Room(UUID.randomUUID(), RoomType.LOBBY, "Lobby", null, null, null, null));
        for (String interest : FakeWorld.INTERESTS.stream().sorted().toList()) {
            addRoom(new PeopleRows.Room(UUID.randomUUID(), RoomType.INTEREST, interest, interest, null, null, null));
        }
        addAvatarOption("female-01", AvatarGroup.FEMALE, 1, true);
        addAvatarOption("female-02", AvatarGroup.FEMALE, 2, true);
        addAvatarOption("male-01", AvatarGroup.MALE, 1, true);
        addAvatarOption("male-02", AvatarGroup.MALE, 2, true);
        addAvatarOption("neutral-01", AvatarGroup.NEUTRAL, 1, true);
        addAvatarOption("retired-01", AvatarGroup.MALE, 9, false);
    }

    public void addAvatarOption(String id, AvatarGroup group, int sortOrder, boolean active) {
        avatarOptions.put(id, new AvatarRows.AvatarOption(id, group, "Avatar " + id, sortOrder, active));
    }

    public AvatarRows.AvatarState avatarStateOf(String userId) {
        return avatarStates.getOrDefault(userId, AvatarRows.AvatarState.NONE);
    }

    /** Messages a user sent on one local date. */
    public int messagesSentOn(String studentId, LocalDate date, ZoneId zone) {
        return (int) messages.stream()
                .filter(m -> m.senderId().equals(studentId) && m.sentAt().atZone(zone).toLocalDate().equals(date))
                .count();
    }

    /** Connections of a student made on one local date. */
    public int connectionsOn(String studentId, LocalDate date, ZoneId zone) {
        int n = 0;
        for (int i = 0; i < connections.size(); i++) {
            String[] c = connections.get(i);
            if ((c[0].equals(studentId) || c[1].equals(studentId))
                    && connectedAt.get(i).atZone(zone).toLocalDate().equals(date)) {
                n++;
            }
        }
        return n;
    }

    private UUID addRoom(PeopleRows.Room room) {
        rooms.put(room.roomId(), room);
        return room.roomId();
    }

    // ---------- setup helpers ----------

    public AuthenticatedUser student(String id, String displayName, boolean visible, String... interests) {
        UserAccount account = new UserAccount(id, displayName + " Fullname", displayName,
                id + "@g.batstate-u.edu.ph", "hash", Role.STUDENT, Set.of());
        world.putAccount(account);
        Student s = new Student();
        s.visible = visible;
        s.interests.addAll(List.of(interests));
        students.put(id, s);
        return AuthenticatedUser.from(account);
    }

    public void setPasswordHash(String userId, String hash) {
        updatePasswordHash(userId, hash);
    }

    public String passwordHashOf(String userId) {
        return world.findById(userId).orElseThrow().passwordHash();
    }

    public UUID interestRoomId(String interest) {
        return rooms.values().stream().filter(r -> interest.equals(r.interest())).findFirst().orElseThrow().roomId();
    }

    /** The organization's room (created on first use, with the FakeWorld's room id). */
    public UUID orgRoomId(UUID orgId) {
        UUID id = world.roomIdOf(orgId);
        rooms.computeIfAbsent(id, k -> new PeopleRows.Room(k, RoomType.ORGANIZATION,
                world.findOrganization(orgId).orElseThrow().name(), null, orgId, null, null));
        return id;
    }

    public void connectDirectly(String a, String b) {
        insertConnection(a, b);
    }

    public int messageCount() {
        return messages.size();
    }

    public int messagesSentBy(String studentId) {
        return (int) messages.stream().filter(m -> m.senderId().equals(studentId)).count();
    }

    public int connectionCount(String studentId) {
        return (int) connections.stream().filter(c -> c[0].equals(studentId) || c[1].equals(studentId)).count();
    }

    public int connectionCount() {
        return connections.size();
    }

    public Set<String> studentIds() {
        return Set.copyOf(students.keySet());
    }

    // ---------- ProfileRepository ----------

    @Override
    public Optional<PeopleRows.StudentProfile> findStudentProfile(String studentId) {
        Student s = students.get(studentId);
        if (s == null) {
            return Optional.empty();
        }
        UserAccount a = world.findById(studentId).orElseThrow();
        AvatarRows.AvatarState avatar = avatarStateOf(studentId);
        return Optional.of(new PeopleRows.StudentProfile(a.userId(), a.fullName(), a.displayName(), a.email(),
                s.bio, s.visible, s.interests.stream().sorted().toList(), avatar.gender(), avatar.avatarId()));
    }

    @Override
    public void updateStudentProfile(String studentId, String displayName, String bio, boolean visibleInMatching) {
        updateDisplayName(studentId, displayName);
        Student s = students.get(studentId);
        s.bio = bio;
        s.visible = visibleInMatching;
    }

    @Override
    public void replaceStudentInterests(String studentId, Set<String> interests) {
        students.get(studentId).interests = new LinkedHashSet<>(interests);
    }

    @Override
    public void updateDisplayName(String userId, String displayName) {
        UserAccount a = world.findById(userId).orElseThrow();
        world.putAccount(new UserAccount(a.userId(), a.fullName(), displayName, a.email(), a.passwordHash(),
                a.role(), a.managedOrgIds()));
    }

    @Override
    public void updatePasswordHash(String userId, String passwordHash) {
        UserAccount a = world.findById(userId).orElseThrow();
        world.putAccount(new UserAccount(a.userId(), a.fullName(), a.displayName(), a.email(), passwordHash,
                a.role(), a.managedOrgIds()));
    }

    // ---------- PeerRepository ----------

    @Override
    public List<PeopleRows.PeerCandidate> peerCandidates(String studentId) {
        Set<String> mine = students.get(studentId).interests;
        List<PeopleRows.PeerCandidate> result = new ArrayList<>();
        students.forEach((id, s) -> {
            if (id.equals(studentId)) {
                return;
            }
            List<String> shared = s.interests.stream().filter(mine::contains).sorted().toList();
            boolean connected = isConnected(studentId, id);
            if (connected || (s.visible && !shared.isEmpty())) {
                result.add(new PeopleRows.PeerCandidate(id, world.findById(id).orElseThrow().displayName(), shared,
                        s.visible, connected, connected ? peerRoomId(studentId, id).orElseThrow() : null,
                        avatarStateOf(id).avatarId()));
            }
        });
        return result;
    }

    @Override
    public boolean isConnected(String a, String b) {
        return connections.stream().anyMatch(c -> (c[0].equals(a) && c[1].equals(b)) || (c[0].equals(b) && c[1].equals(a)));
    }

    /** Like the database: a duplicate in either direction fails, and a trigger creates the Direct room. */
    @Override
    public void insertConnection(String from, String to) {
        if (isConnected(from, to)) {
            throw new DuplicateKeyException("peer_pair_uq");
        }
        connections.add(new String[] { from, to });
        connectedAt.add(CONNECTED_AT);
        addRoom(new PeopleRows.Room(UUID.randomUUID(), RoomType.PEER, "Direct", null, null, from, to));
    }

    @Override
    public Optional<UUID> peerRoomId(String a, String b) {
        return rooms.values().stream()
                .filter(r -> r.type() == RoomType.PEER && r.hasParticipant(a) && r.hasParticipant(b))
                .map(PeopleRows.Room::roomId)
                .findFirst();
    }

    // ---------- ChatRepository ----------

    @Override
    public Optional<PeopleRows.Room> findRoom(UUID roomId) {
        for (var org : world.searchOrganizations(null, null, null)) {
            orgRoomId(org.orgId());
        }
        return Optional.ofNullable(rooms.get(roomId));
    }

    private PeopleRows.RoomListing listing(PeopleRows.Room r, String viewer) {
        String title = switch (r.type()) {
            case ORGANIZATION -> world.findOrganization(r.orgId()).orElseThrow().name();
            case PEER -> world.findById(r.otherParticipant(viewer)).orElseThrow().displayName();
            default -> r.name();
        };
        Optional<PeopleRows.ChatMessage> last = messages.stream().filter(m -> m.roomId().equals(r.roomId()))
                .max(Comparator.comparingLong(PeopleRows.ChatMessage::id));
        String avatarId = r.type() == RoomType.PEER ? avatarStateOf(r.otherParticipant(viewer)).avatarId() : null;
        return new PeopleRows.RoomListing(r, title, last.map(PeopleRows.ChatMessage::senderName).orElse(null),
                last.map(PeopleRows.ChatMessage::message).orElse(null), last.map(PeopleRows.ChatMessage::sentAt).orElse(null),
                avatarId);
    }

    @Override
    public List<PeopleRows.RoomListing> studentRooms(String studentId) {
        Set<UUID> myOrgs = world.memberOrgIds(studentId);
        myOrgs.forEach(this::orgRoomId);
        return rooms.values().stream()
                .filter(r -> switch (r.type()) {
                    case LOBBY, INTEREST -> true;
                    case ORGANIZATION -> myOrgs.contains(r.orgId());
                    case PEER -> r.hasParticipant(studentId);
                })
                .map(r -> listing(r, studentId))
                .toList();
    }

    @Override
    public List<PeopleRows.RoomListing> moderationRooms(boolean includeCampusRooms, Set<UUID> orgScope) {
        findRoom(lobbyId);   // makes sure every organization room exists
        return rooms.values().stream()
                .filter(r -> switch (r.type()) {
                    case LOBBY, INTEREST -> includeCampusRooms;
                    case ORGANIZATION -> orgScope == null || orgScope.contains(r.orgId());
                    case PEER -> false;
                })
                .map(r -> listing(r, ""))
                .toList();
    }

    @Override
    public List<PeopleRows.ChatMessage> messages(UUID roomId, Long beforeId, Long afterId, int limit) {
        List<PeopleRows.ChatMessage> inRoom = messages.stream().filter(m -> m.roomId().equals(roomId))
                .map(this::withCurrentAvatar).toList();
        if (afterId != null) {
            return inRoom.stream().filter(m -> m.id() > afterId).limit(limit).toList();
        }
        List<PeopleRows.ChatMessage> older = inRoom.stream().filter(m -> beforeId == null || m.id() < beforeId).toList();
        return older.subList(Math.max(0, older.size() - limit), older.size());
    }

    @Override
    public PeopleRows.ChatMessage insertMessage(UUID roomId, String senderId, String senderName, String message) {
        long id = nextMessageId++;
        PeopleRows.ChatMessage m = new PeopleRows.ChatMessage(id, roomId, senderId, senderName, message,
                Instant.parse("2026-11-24T02:00:00Z").plusSeconds(id), null);
        messages.add(m);
        return withCurrentAvatar(m);
    }

    /** Like the database join: the sender's avatar is read when the message is read. */
    private PeopleRows.ChatMessage withCurrentAvatar(PeopleRows.ChatMessage m) {
        return new PeopleRows.ChatMessage(m.id(), m.roomId(), m.senderId(), m.senderName(), m.message(), m.sentAt(),
                avatarStateOf(m.senderId()).avatarId());
    }

    @Override
    public Optional<PeopleRows.ChatMessage> findMessage(long messageId) {
        return messages.stream().filter(m -> m.id() == messageId).findFirst().map(this::withCurrentAvatar);
    }

    // ---------- AvatarRepository ----------

    @Override
    public List<AvatarRows.AvatarOption> options() {
        return avatarOptions.values().stream()
                .sorted(Comparator.comparingInt(AvatarRows.AvatarOption::sortOrder)
                        .thenComparing(AvatarRows.AvatarOption::avatarId))
                .toList();
    }

    @Override
    public Optional<AvatarRows.AvatarOption> findOption(String avatarId) {
        return Optional.ofNullable(avatarOptions.get(avatarId));
    }

    @Override
    public Optional<AvatarRows.AvatarState> findState(String userId) {
        return world.findById(userId).map(a -> avatarStateOf(userId));
    }

    @Override
    public void updateAvatar(String userId, String avatarId) {
        AvatarRows.AvatarState s = avatarStateOf(userId);
        avatarStates.put(userId, new AvatarRows.AvatarState(s.gender(), avatarId, s.noticeSent()));
    }

    @Override
    public void updateGender(String userId, Gender gender) {
        AvatarRows.AvatarState s = avatarStateOf(userId);
        avatarStates.put(userId, new AvatarRows.AvatarState(gender, s.avatarId(), s.noticeSent()));
    }

    @Override
    public boolean markNoticeSent(String userId) {
        AvatarRows.AvatarState s = avatarStateOf(userId);
        if (s.noticeSent() || world.findById(userId).isEmpty()) {
            return false;
        }
        avatarStates.put(userId, new AvatarRows.AvatarState(s.gender(), s.avatarId(), true));
        return true;
    }

    @Override
    public boolean deleteMessage(long messageId) {
        return messages.removeIf(m -> m.id() == messageId);
    }
}
