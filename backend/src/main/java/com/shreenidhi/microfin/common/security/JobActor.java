package com.shreenidhi.microfin.common.security;

import java.util.Optional;

/** Thread-local actor set and cleared by {@code JobRunner} so JPA auditing records the system actor for jobs. */
public final class JobActor {

    private static final ThreadLocal<Long> CURRENT = new ThreadLocal<>();

    private JobActor() {
    }

    public static void set(long userId) {
        CURRENT.set(userId);
    }

    public static Optional<Long> get() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static void clear() {
        CURRENT.remove();
    }
}

