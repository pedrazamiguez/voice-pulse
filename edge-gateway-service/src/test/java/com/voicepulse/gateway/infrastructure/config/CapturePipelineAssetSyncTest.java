package com.voicepulse.gateway.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Browser capture asset parity between softphone and operator console")
class CapturePipelineAssetSyncTest {

    private static final Path SOFTPHONE_DIR =
            Path.of("src/main/resources/static/softphone").toAbsolutePath();
    private static final Path CONSOLE_DIR =
            Path.of("../routing-handoff-service/src/main/resources/static/console")
                    .toAbsolutePath()
                    .normalize();

    @Test
    @DisplayName("capture-pipeline.js copies are byte-identical")
    void capturePipeline_copiesAreIdentical() throws IOException {
        assertIdentical("capture-pipeline.js");
    }

    @Test
    @DisplayName("audio-processor.worklet.js copies are byte-identical")
    void worklet_copiesAreIdentical() throws IOException {
        assertIdentical("audio-processor.worklet.js");
    }

    private static void assertIdentical(String fileName) throws IOException {
        Path softphone = SOFTPHONE_DIR.resolve(fileName);
        Path console = CONSOLE_DIR.resolve(fileName);

        assertThat(softphone).exists();
        assertThat(console).exists();
        assertThat(Files.readString(console)).isEqualTo(Files.readString(softphone));
    }
}
