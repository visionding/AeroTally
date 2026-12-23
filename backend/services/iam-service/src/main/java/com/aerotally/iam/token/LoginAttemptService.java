package com.aerotally.iam.token;

import java.util.Optional;

/**
 * Tracks failed logins per email+IP and per account so that both IP rotation and
 * header spoofing cannot bypass the lockout threshold.
 */
public interface LoginAttemptService {

    Optional<Long> lockRemainingMinutes(String email, String ip);

    void recordFailure(String email, String ip);

    void clear(String email, String ip);
}
