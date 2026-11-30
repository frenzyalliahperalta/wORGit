package edu.bsu.worgit.repository;

import java.util.List;
import java.util.Optional;

import edu.bsu.worgit.domain.AvatarRows;
import edu.bsu.worgit.domain.Gender;

/** avatar_options and the avatar columns of users (gender, avatar_id, avatar_notice_sent). */
public interface AvatarRepository {

    /** Every avatar_options row, active or not, in sort order. */
    List<AvatarRows.AvatarOption> options();

    Optional<AvatarRows.AvatarOption> findOption(String avatarId);

    /** Empty when the user id is unknown. */
    Optional<AvatarRows.AvatarState> findState(String userId);

    /** avatarId null = back to the neutral default. */
    void updateAvatar(String userId, String avatarId);

    void updateGender(String userId, Gender gender);

    /**
     * Sets avatar_notice_sent once. True only for the call that changed it from false to true, so two
     * logins at the same moment cannot both send the notice.
     */
    boolean markNoticeSent(String userId);
}
