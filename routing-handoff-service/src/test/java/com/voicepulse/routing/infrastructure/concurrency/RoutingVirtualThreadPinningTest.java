package com.voicepulse.routing.infrastructure.concurrency;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.routing.infrastructure.ws.OperatorConsoleSessionRegistry;
import com.voicepulse.routing.infrastructure.ws.VirtualThreadTaskOffloader;
import com.voicepulse.routing.infrastructure.ws.config.OperatorConsoleProperties;
import com.voicepulse.shared.model.CallId;
import java.nio.file.Path;
import java.time.Duration;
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

@DisplayName("Routing Handoff Service JFR Virtual Thread Pinning Audit Tests")
class RoutingVirtualThreadPinningTest {

    @Test
    @DisplayName("Zero jdk.VirtualThreadPinned events across VirtualThreadTaskOffloader & Registry")
    void zeroVirtualThreadPinningEvents(@TempDir Path tempDir) throws Exception {
        Path jfrFile = tempDir.resolve("routing-vt-pinning.jfr");
        VirtualThreadTaskOffloader offloader = new VirtualThreadTaskOffloader();
        OperatorConsoleProperties consoleProperties =
                new OperatorConsoleProperties("ws://localhost:8080", Duration.ofSeconds(10), 256);
        OperatorConsoleSessionRegistry registry =
                new OperatorConsoleSessionRegistry(consoleProperties);

        try (Recording recording = new Recording()) {
            recording.enable("jdk.VirtualThreadPinned");
            recording.start();

            int tasks = 32;
            CountDownLatch latch = new CountDownLatch(tasks);
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int i = 0; i < tasks; i++) {
                    final int idx = i;
                    executor.submit(
                            () -> {
                                try {
                                    offloader
                                            .supply(
                                                    () -> {
                                                        registry.totalActiveConnections();
                                                        return CallId.generate().toString()
                                                                + "-"
                                                                + idx;
                                                    })
                                            .block();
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
