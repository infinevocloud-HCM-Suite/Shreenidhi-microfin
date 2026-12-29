package com.shreenidhi.microfin.common.reports;

/** Thread-bound flag indicating whether calls should route to the report datasource. */
public final class ReportDatasourceContext {

    private static final ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);

    private ReportDatasourceContext() {
    }

    public static boolean isReport() {
        return DEPTH.get() > 0;
    }

    public static Scope enter() {
        DEPTH.set(DEPTH.get() + 1);
        return () -> {
            int next = DEPTH.get() - 1;
            if (next <= 0) {
                DEPTH.remove();
            } else {
                DEPTH.set(next);
            }
        };
    }

    /** Temporarily suspends report routing on this thread so primary writes (e.g. download logs) hit sn_app. */
    public static Scope enterPrimary() {
        int saved = DEPTH.get();
        DEPTH.remove();
        return () -> {
            if (saved <= 0) {
                DEPTH.remove();
            } else {
                DEPTH.set(saved);
            }
        };
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}

