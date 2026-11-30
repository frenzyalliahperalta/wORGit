package edu.bsu.worgit.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import edu.bsu.worgit.domain.AuthenticatedUser;
import edu.bsu.worgit.domain.AvatarGroup;
import edu.bsu.worgit.domain.AvatarRows;
import edu.bsu.worgit.domain.Gender;
import edu.bsu.worgit.domain.Messages;
import edu.bsu.worgit.domain.NotificationType;
import edu.bsu.worgit.domain.Permissions;
import edu.bsu.worgit.domain.UserAccount;
import edu.bsu.worgit.exception.InvalidInputException;
import edu.bsu.worgit.exception.NotFoundException;
import edu.bsu.worgit.repository.AvatarRepository;
import edu.bsu.worgit.repository.NotificationRepository;

/**
 * Avatars for students, facilitators and advisers: any active avatar can be chosen freely in My Profile
 * (no unlocking). Everyone starts with the neutral default (avatar_id null). The gender answer only orders the
 * picker. The System Administrator gets neither.
 */
@Service
public class AvatarService {

    private final AvatarRepository avatars;
    private final NotificationRepository notifications;

    public AvatarService(AvatarRepository avatars, NotificationRepository notifications) {
        this.avatars = avatars;
        this.notifications = notifications;
    }

    public AvatarViews.AvatarCatalog catalog(AuthenticatedUser actor) {
        Permissions.requireAvatarUser(actor);
        return catalogOf(requireState(actor.userId()));
    }

    /** Any active avatar, or null for the neutral default. Unknown or retired ids are refused. */
    @Transactional
    public AvatarViews.AvatarCatalog choose(AuthenticatedUser actor, AvatarViews.AvatarInput input) {
        Permissions.requireAvatarUser(actor);
        requireState(actor.userId());
        String id = input == null || input.avatarId() == null ? null : input.avatarId().strip();
        if (id != null) {
            boolean offered = avatars.findOption(id).map(AvatarRows.AvatarOption::active).orElse(false);
            if (!offered) {
                throw new InvalidInputException(Messages.AVATAR_UNKNOWN, "avatarId");
            }
        }
        avatars.updateAvatar(actor.userId(), id);
        return catalog(actor);
    }

    /** The first-login question; it can be changed later. */
    @Transactional
    public AvatarViews.AvatarCatalog setGender(AuthenticatedUser actor, AvatarViews.GenderInput input) {
        Permissions.requireAvatarUser(actor);
        requireState(actor.userId());
        Gender gender = Gender.parse(input == null ? null : input.gender())
                .orElseThrow(() -> new InvalidInputException(Messages.GENDER_INVALID, "gender"));
        avatars.updateGender(actor.userId(), gender);
        return catalog(actor);
    }

    /**
     * Runs right after a successful login. Sends the one-time AVATAR notice to students, facilitators and
     * advisers (also to accounts that existed before avatars), and returns the avatar settings for the
     * login answer. The System Administrator gets AvatarState.NONE and no notice.
     */
    @Transactional
    public AvatarRows.AvatarState onLogin(UserAccount user) {
        if (!Permissions.hasAvatar(user.role())) {
            return AvatarRows.AvatarState.NONE;
        }
        AvatarRows.AvatarState state = avatars.findState(user.userId()).orElse(AvatarRows.AvatarState.NONE);
        if (!state.noticeSent() && avatars.markNoticeSent(user.userId())) {
            notifications.insertNotification(user.userId(), NotificationType.AVATAR, Messages.AVATAR_NOTICE);
            return new AvatarRows.AvatarState(state.gender(), state.avatarId(), true);
        }
        return state;
    }

    private AvatarRows.AvatarState requireState(String userId) {
        return avatars.findState(userId).orElseThrow(NotFoundException::new);
    }

    private AvatarViews.AvatarCatalog catalogOf(AvatarRows.AvatarState state) {
        AvatarGroup first = state.gender() == null ? AvatarGroup.NEUTRAL : state.gender().preferredGroup();
        List<AvatarRows.AvatarOption> active = new ArrayList<>(avatars.options().stream()
                .filter(AvatarRows.AvatarOption::active)
                .toList());
        active.sort(Comparator.comparingInt((AvatarRows.AvatarOption o) -> o.group() == first ? 0 : 1)
                .thenComparingInt(o -> o.group().ordinal())
                .thenComparingInt(AvatarRows.AvatarOption::sortOrder)
                .thenComparing(AvatarRows.AvatarOption::avatarId));
        List<AvatarViews.AvatarChoice> choices = active.stream()
                .map(o -> new AvatarViews.AvatarChoice(o.avatarId(), o.group(), o.label()))
                .toList();
        return new AvatarViews.AvatarCatalog(state.avatarId(), state.gender(), choices);
    }
}
