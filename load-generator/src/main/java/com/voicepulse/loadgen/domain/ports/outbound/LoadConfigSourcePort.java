package com.voicepulse.loadgen.domain.ports.outbound;

import java.util.Optional;

/**
 * Driven port for reading externalized load-test configuration properties and runtime overrides.
 */
public interface LoadConfigSourcePort {

    /** Returns the raw property value for {@code key} if present and non-blank. */
    Optional<String> findRawValue(String key);

    /** Returns the raw property value for {@code key}, throwing if missing or blank. */
    String requireRawValue(String key);
}
