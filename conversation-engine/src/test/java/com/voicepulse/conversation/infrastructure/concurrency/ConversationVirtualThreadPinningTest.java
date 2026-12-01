package com.voicepulse.conversation.infrastructure.concurrency;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.conversation.domain.statemachine.ConversationSession;
import com.voicepulse.conversation.domain.vad.TrailingSilenceEvaluator;
import com.voicepulse.conversation.infrastructure.kafka.sequence.SessionSequenceTracker;
import com.voicepulse.shared.model.CallId;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("Conversation Engine JFR Virtual Thread Pinning Audit Tests")
class ConversationVirtualThreadPinningTest {

    @Test
    @DisplayName(
            "Zero jdk.VirtualThreadPinned events across ConversationSession,"
                    + " TrailingSilenceEvaluator, and SessionSequenceTracker")
    void zeroVirtualThreadPinningEvents(@TempDir Path tempDir) throws Exception {
        Path jfrFile = tempDir.resolve("conversation-vt-pinning.jfr");

        try (Recording recording = new Recording()) {
            recording.enable("jdk.VirtualThreadPinned");
            recording.start();

            int virtualThreadCount = 32;
            CountDownLatch latch = new CountDownLatch(virtualThreadCount);
            byte[] silentPcm = new byte[320];

            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int i = 0; i < virtualThreadCount; i++) {
                    executor.submit(
                            () -> {
                                try {
                                    CallId callId = CallId.generate();
                                    ConversationSession session =
                                            ConversationSession.start(callId, Instant.now());
                                    session.greet(Instant.now());
                                    session.recordTurn(Instant.now());

                                    TrailingSilenceEvaluator evaluator =
                                            new TrailingSilenceEvaluator();
                                    SessionSequenceTracker tracker =
                                            new SessionSequenceTracker(callId);

                                    for (long seq = 0; seq < 20; seq++) {
                                        tracker.verify(seq);
                                        evaluator.evaluate(silentPcm);
                                    }
                                } finally {
                                    latch.countDown();
                                }
                            });
                }
            }

            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
            recording.stop();
            recording.dump(jfrFile);
        }

        List<RecordedEvent> pinnedEvents =
                RecordingFile.readAllEvents(jfrFile).stream()
                        .filter(e -> "jdk.VirtualThreadPinned".equals(e.getEventType().getName()))
                        .toList();

        assertThat(pinnedEvents).isEmpty();
    }
}
