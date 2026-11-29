package com.voicepulse.shared.infrastructure.tracing;

import io.micrometer.context.ContextExecutorService;
import io.micrometer.context.ContextSnapshotFactory;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

/** Wraps executors and executor services with Micrometer context propagation across threads. */
public final class ContextPropagatingExecutor {

    private static final ContextSnapshotFactory SNAPSHOT_FACTORY =
            ContextSnapshotFactory.builder().build();

    private ContextPropagatingExecutor() {}

    /**
     * Wraps an {@link ExecutorService} so Micrometer Observation, TraceContext, and MDC
     * thread-locals are captured on task submission and restored on execution.
     */
    public static ExecutorService wrap(ExecutorService delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return ContextExecutorService.wrap(delegate, SNAPSHOT_FACTORY);
    }

    /**
     * Wraps an {@link Executor} so Micrometer Observation, TraceContext, and MDC thread-locals are
     * captured on task submission and restored on execution.
     */
    public static Executor wrap(Executor delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return command -> delegate.execute(SNAPSHOT_FACTORY.captureAll().wrap(command));
    }
}
