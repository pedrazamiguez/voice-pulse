package com.voicepulse.conversation.infrastructure.kafka.worker;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.shared.model.CallId;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("PinnedAudioWorkerPool Bounded Queue & Backpressure Tests")
class PinnedAudioWorkerPoolBackpressureTest {

    private PinnedAudioWorkerPool pool;

    @AfterEach
    void tearDown() {
        if (pool != null) {
            pool.stop();
        }
    }

    @Test
    @DisplayName("Preserves strict FIFO order per callId on bounded stripe queue")
    void preservesFifoOrderOnBoundedQueue() throws InterruptedException {
        pool = new PinnedAudioWorkerPool(4, 64, Duration.ofMillis(50));
        CallId callId = CallId.generate();
        int taskCount = 32;
        List<Integer> observed = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch latch = new CountDownLatch(taskCount);

        for (int i = 0; i < taskCount; i++) {
            final int seq = i;
            pool.dispatch(
                    callId,
                    () -> {
                        observed.add(seq);
                        latch.countDown();
                    });
        }

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(observed).hasSize(taskCount).isSorted();
        assertThat(pool.rejectedTasks()).isZero();
    }

    @Test
    @DisplayName("Sheds excess tasks and increments saturation/rejected counters on offer timeout")
    void shedsTasksWhenBoundedQueueSaturates() throws InterruptedException {
        pool = new PinnedAudioWorkerPool(1, 2, Duration.ofMillis(5));
        CallId callId = CallId.generate();
        CountDownLatch blocker = new CountDownLatch(1);

        // 1 task running + 2 tasks queued = full
        pool.dispatch(
                callId,
                () -> {
                    try {
                        blocker.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                });
        pool.dispatch(callId, () -> {});
        pool.dispatch(callId, () -> {});

        // 4th task hits full queue and times out after 5ms
        pool.dispatch(callId, () -> {});

        assertThat(pool.saturationEvents()).isGreaterThanOrEqualTo(1L);
        assertThat(pool.rejectedTasks()).isGreaterThanOrEqualTo(1L);

        blocker.countDown();
    }
}
