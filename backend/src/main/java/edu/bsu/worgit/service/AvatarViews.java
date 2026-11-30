package edu.bsu.worgit.service;

import java.util.List;

import edu.bsu.worgit.domain.AvatarGroup;
import edu.bsu.worgit.domain.Gender;

/** What the app receives for avatars and the gender question (sent as JSON; null fields are left out). */
public final class AvatarViews {
    private AvatarViews() {}

    public record AvatarChoice(String avatarId, AvatarGroup group, String label) {}

    /**
     * The picker of My Profile. avatarId: the one worn now (left out = the neutral default). gender: left out
     * until answered. avatars: every active avatar, the group matching the gender first.
     */
    public record AvatarCatalog(String avatarId, Gender gender, List<AvatarChoice> avatars) {}

    /** PUT body. avatarId null (or left out) goes back to the neutral default. */
    public record AvatarInput(String avatarId) {}

    /** PUT body: MALE, FEMALE or PREFER_NOT_TO_SAY. */
    public record GenderInput(String gender) {}
}
