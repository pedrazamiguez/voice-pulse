package com.voicepulse.loadgen.domain.model;

/**
 * Sealed hierarchy representing supported load-test execution presets.
 *
 * <p>Each preset maps to a profile key in {@code load-profiles.properties} whose values can be
 * overridden at runtime via system properties or environment variables.
 */
public sealed interface LoadProfilePreset
        permits LoadProfilePreset.Smoke,
                LoadProfilePreset.Soak,
                LoadProfilePreset.StormSurge,
                LoadProfilePreset.Custom {

    String profileKey();

    /** Fast local smoke profile (200 concurrent callers). */
    record Smoke() implements LoadProfilePreset {
        @Override
        public String profileKey() {
            return "smoke";
        }
    }

    /** Sustained 100-caller soak profile (10-15 minutes) for GC and direct-memory stability. */
    record Soak() implements LoadProfilePreset {
        @Override
        public String profileKey() {
            return "soak";
        }
    }

    /** Full 10,000 concurrent caller storm-surge profile. */
    record StormSurge() implements LoadProfilePreset {
        @Override
        public String profileKey() {
            return "storm_surge";
        }
    }

    /** Custom profile inheriting defaults from a named base profile key. */
    record Custom(String baseProfileKey) implements LoadProfilePreset {
        public Custom {
            if (baseProfileKey == null || baseProfileKey.isBlank()) {
                throw new IllegalArgumentException("baseProfileKey must not be blank");
            }
        }

        @Override
        public String profileKey() {
            return baseProfileKey;
        }
    }
}
