package com.jobradar.matching.application;

import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.FeedbackStore;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.UserProfileStore;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** user.deleted: erases every row matching holds about the user, in one transaction. */
@Service
public class UserErasure {

    private final MatchStore matches;
    private final FeedbackStore feedback;
    private final BulletStore bullets;
    private final UserProfileStore users;

    public UserErasure(MatchStore matches, FeedbackStore feedback, BulletStore bullets, UserProfileStore users) {
        this.matches = matches;
        this.feedback = feedback;
        this.bullets = bullets;
        this.users = users;
    }

    @Transactional
    public void erase(UUID userId) {
        matches.deleteUser(userId);
        feedback.deleteUser(userId);
        bullets.deleteUser(userId);
        users.delete(userId);
    }
}
