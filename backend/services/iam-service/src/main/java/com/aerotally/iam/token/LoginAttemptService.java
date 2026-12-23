package com.aerotally.iam.token;

import java.util.Optional;

public interface LoginAttemptService {

    Optional<Long> lockRemainingMinutes(String email, String ip);

    void recordFailure(String email, String ip);

    void clear(String email, String ip);
}
