package com.voicepulse.shared.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.context.ContextRegistry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ContextPropagatingExecutorTest {

    private static final ThreadLocal<String> CALL_ID_LOCAL = new ThreadLocal<>();

    static {
        ContextRegistry.getInstance()
                .registerThreadLocalAccessor(
                        "voicepulse-call-id-test",
                        CALL_ID_LOCAL::get,
                        value -> {
                            if (value == null) {
                                CALL_ID_LOCAL.remove();
                            } else {
                                CALL_ID_LOCAL.set(value);
                            }
                        },
                        CALL_ID_LOCAL::remove);
    }

    @Test
    void shouldPropagateThreadLocalContextAcrossWrappedExecutorService() throws Exception {
        ExecutorService wrapped =
                ContextPropagatingExecutor.wrap(Executors.newVirtualThreadPerTaskExecutor());
        AtomicReference<String> capturedCallId = new AtomicReference<>();

        try {
            CALL_ID_LOCAL.set("call-163");
            CompletableFuture<Void> future =
                    CompletableFuture.runAsync(
                            () -> capturedCallId.set(CALL_ID_LOCAL.get()), wrapped);
            future.get();
        } finally {
            CALL_ID_LOCAL.remove();
            wrapped.shutdownNow();
        }

        assertThat(capturedCallId.get()).isEqualTo("call-163");
    }

    @Test
    void shouldRejectNullDelegate() {
        assertThatThrownBy(() -> ContextPropagatingExecutor.wrap((ExecutorService) null))
                .isInstanceOf(NullPointerException.class);
    }
}
