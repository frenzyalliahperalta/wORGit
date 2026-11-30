package edu.bsu.worgit.domain;

import java.util.Optional;

/**
 * users.gender. Asked once after the first login (students, facilitators, advisers); null until answered.
 * It only decides which avatar group the picker lists first; every avatar can still be chosen.
 */
public enum Gender {
    MALE,
    FEMALE,
    PREFER_NOT_TO_SAY;

    /** The avatar group listed first for this answer: no answer or "prefer not to say" starts with NEUTRAL. */
    public AvatarGroup preferredGroup() {
        return switch (this) {
            case MALE -> AvatarGroup.MALE;
            case FEMALE -> AvatarGroup.FEMALE;
            case PREFER_NOT_TO_SAY -> AvatarGroup.NEUTRAL;
        };
    }

    /** Exact, case-sensitive match of the stored value; anything else is empty. */
    public static Optional<Gender> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        for (Gender g : values()) {
            if (g.name().equals(value)) {
                return Optional.of(g);
            }
        }
        return Optional.empty();
    }
}
