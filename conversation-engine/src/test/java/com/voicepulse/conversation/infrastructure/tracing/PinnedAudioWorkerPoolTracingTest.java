package com.voicepulse.conversation.infrastructure.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.conversation.infrastructure.kafka.worker.PinnedAudioWorkerPool;
import com.voicepulse.shared.model.CallId;
import io.micrometer.context.ContextRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class PinnedAudioWorkerPoolTracingTest {

    static {
        ContextRegistry.getInstance()
                .registerThreadLocalAccessor(
                        "mdc-worker-test",
                        MDC::getCopyOfContextMap,
                        (Map<String, String> map) -> {
                            if (map == null) {
                                MDC.clear();
                            } else {
                                MDC.setContextMap(map);
                            }
                        },
                        MDC::clear);
    }

    @Test
    void shouldPropagateMdcAndPreserveStrictFifoOrderingPerCallId() throws Exception {
        PinnedAudioWorkerPool pool = new PinnedAudioWorkerPool(4);
        CallId callId = CallId.generate();
        List<Integer> observedOrder = Collections.synchronizedList(new ArrayList<>());
        List<String> observedMdcCallIds = Collections.synchronizedList(new ArrayList<>());

        try {
            MDC.put("callId", callId.toString());
            List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                final int seq = i;
                futures.add(
                        pool.dispatch(
                                callId,
                                () -> {
                                    observedOrder.add(seq);
                                    observedMdcCallIds.add(MDC.get("callId"));
                                }));
            }
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).get();
        } finally {
            MDC.clear();
            pool.close();
        }

        assertThat(observedOrder).containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8, 9);
        assertThat(observedMdcCallIds).hasSize(10).containsOnly(callId.toString());
    }
}
