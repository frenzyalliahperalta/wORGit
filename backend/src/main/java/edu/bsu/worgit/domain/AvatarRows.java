package edu.bsu.worgit.domain;

/** Read models of the avatar feature. */
public final class AvatarRows {
    private AvatarRows() {}

    /** An avatar_options row. Inactive avatars stay valid for people who already wear them but are not offered. */
    public record AvatarOption(String avatarId, AvatarGroup group, String label, int sortOrder, boolean active) {}

    /**
     * A user's avatar settings (users.gender, users.avatar_id, users.avatar_notice_sent).
     * gender null = not answered yet; avatarId null = the neutral default avatar.
     */
    public record AvatarState(Gender gender, String avatarId, boolean noticeSent) {

        public static final AvatarState NONE = new AvatarState(null, null, false);
    }
}
