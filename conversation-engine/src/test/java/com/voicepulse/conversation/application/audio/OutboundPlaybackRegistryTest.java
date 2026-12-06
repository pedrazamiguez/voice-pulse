package com.voicepulse.conversation.application.audio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.shared.model.CallId;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("OutboundPlaybackRegistry Application Unit Tests")
class OutboundPlaybackRegistryTest {

    private final OutboundPlaybackRegistry registry = new OutboundPlaybackRegistry();

    @Test
    @DisplayName("Allocates monotonic turnIds per callId and supersedes previous turn")
    void beginTurn_incrementsMonotonicallyAndSupersedesPriorTurn() {
        CallId callA = CallId.generate();
        CallId callB = CallId.generate();

        long turnA1 = registry.beginTurn(callA);
        long turnB1 = registry.beginTurn(callB);
        assertThat(turnA1).isEqualTo(1L);
        assertThat(turnB1).isEqualTo(1L);
        assertThat(registry.isTurnActive(callA, turnA1)).isTrue();
        assertThat(registry.isTurnActive(callB, turnB1)).isTrue();
        assertThat(registry.activeCallCount()).isEqualTo(2);

        CompletableFuture<Void> taskA1 = new CompletableFuture<>();
        registry.attachTask(callA, turnA1, taskA1);

        long turnA2 = registry.beginTurn(callA);
        assertThat(turnA2).isEqualTo(2L);
        assertThat(registry.isTurnActive(callA, turnA1)).isFalse();
        assertThat(registry.isTurnActive(callA, turnA2)).isTrue();
        assertThat(taskA1.isCancelled()).isTrue();
        assertThat(registry.isTurnActive(callB, turnB1)).isTrue();
    }

    @Test
    @DisplayName("cancelActiveTurn invalidates active turn and interrupts attached task")
    void cancelActiveTurn_invalidatesTurnAndInterruptsTask() {
        CallId callId = CallId.generate();
        long turnId = registry.beginTurn(callId);
        CompletableFuture<Void> runningTask = new CompletableFuture<>();
        registry.attachTask(callId, turnId, runningTask);

        boolean cancelled = registry.cancelActiveTurn(callId);

        assertThat(cancelled).isTrue();
        assertThat(runningTask.isCancelled()).isTrue();
        assertThat(registry.isTurnActive(callId, turnId)).isFalse();
        assertThat(registry.cancelActiveTurn(callId)).isFalse();
    }

    @Test
    @DisplayName("attachTask immediately cancels task if turn was already cancelled or unknown")
    void attachTask_alreadyCancelledOrUnknown_cancelsTaskImmediately() {
        CallId unknownCall = CallId.generate();
        CompletableFuture<Void> unknownTask = new CompletableFuture<>();
        registry.attachTask(unknownCall, 1L, unknownTask);
        assertThat(unknownTask.isCancelled()).isTrue();

        CallId callId = CallId.generate();
        long turnId = registry.beginTurn(callId);
        registry.cancelActiveTurn(callId);
        CompletableFuture<Void> lateTask = new CompletableFuture<>();
        registry.attachTask(callId, turnId, lateTask);
        assertThat(lateTask.isCancelled()).isTrue();
    }

    @Test
    @DisplayName("evict cancels active task and removes callId from registry")
    void evict_cancelsTaskAndRemovesEntry() {
        CallId callId = CallId.generate();
        long turnId = registry.beginTurn(callId);
        Future<Void> task = new CompletableFuture<>();
        registry.attachTask(callId, turnId, task);

        registry.evict(callId);

        assertThat(task.isCancelled()).isTrue();
        assertThat(registry.isTurnActive(callId, turnId)).isFalse();
        assertThat(registry.activeCallCount()).isZero();
    }

    @Test
    @DisplayName("Rejects null arguments")
    void nullArguments_throwNullPointerException() {
        CallId callId = CallId.generate();
        Future<Void> task = CompletableFuture.completedFuture(null);

        assertThatThrownBy(() -> registry.beginTurn(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.attachTask(null, 1L, task))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.attachTask(callId, 1L, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.isTurnActive(null, 1L))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.cancelActiveTurn(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> registry.evict(null)).isInstanceOf(NullPointerException.class);
    }
}
