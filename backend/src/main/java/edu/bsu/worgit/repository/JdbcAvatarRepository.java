package edu.bsu.worgit.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import edu.bsu.worgit.domain.AvatarGroup;
import edu.bsu.worgit.domain.AvatarRows;
import edu.bsu.worgit.domain.Gender;

@Repository
public class JdbcAvatarRepository implements AvatarRepository {

    private static final String OPTION_COLUMNS = "avatar_id, avatar_group, label, sort_order, active";

    private final JdbcClient jdbc;

    public JdbcAvatarRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static AvatarRows.AvatarOption mapOption(ResultSet rs) throws SQLException {
        return new AvatarRows.AvatarOption(
                rs.getString("avatar_id"),
                AvatarGroup.valueOf(rs.getString("avatar_group")),
                rs.getString("label"),
                rs.getInt("sort_order"),
                rs.getBoolean("active"));
    }

    @Override
    public List<AvatarRows.AvatarOption> options() {
        return jdbc.sql("SELECT " + OPTION_COLUMNS + " FROM avatar_options ORDER BY sort_order, avatar_id")
                .query((rs, n) -> mapOption(rs))
                .list();
    }

    @Override
    public Optional<AvatarRows.AvatarOption> findOption(String avatarId) {
        return jdbc.sql("SELECT " + OPTION_COLUMNS + " FROM avatar_options WHERE avatar_id = :id")
                .param("id", avatarId)
                .query((rs, n) -> mapOption(rs))
                .optional();
    }

    @Override
    public Optional<AvatarRows.AvatarState> findState(String userId) {
        return jdbc.sql("SELECT gender, avatar_id, avatar_notice_sent FROM users WHERE user_id = :id")
                .param("id", userId)
                .query((rs, n) -> new AvatarRows.AvatarState(
                        Gender.parse(rs.getString("gender")).orElse(null),
                        rs.getString("avatar_id"),
                        rs.getBoolean("avatar_notice_sent")))
                .optional();
    }

    @Override
    public void updateAvatar(String userId, String avatarId) {
        if (avatarId == null) {   // a typed NULL, no driver guessing
            jdbc.sql("UPDATE users SET avatar_id = NULL WHERE user_id = :id").param("id", userId).update();
            return;
        }
        jdbc.sql("UPDATE users SET avatar_id = :avatar WHERE user_id = :id")
                .param("avatar", avatarId)
                .param("id", userId)
                .update();
    }

    @Override
    public void updateGender(String userId, Gender gender) {
        jdbc.sql("UPDATE users SET gender = :gender WHERE user_id = :id")
                .param("gender", gender.name())
                .param("id", userId)
                .update();
    }

    @Override
    public boolean markNoticeSent(String userId) {
        return jdbc.sql("UPDATE users SET avatar_notice_sent = true WHERE user_id = :id AND NOT avatar_notice_sent")
                .param("id", userId)
                .update() == 1;
    }
}
