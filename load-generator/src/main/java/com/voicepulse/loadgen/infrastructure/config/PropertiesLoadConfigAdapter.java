package com.voicepulse.loadgen.infrastructure.config;

import com.voicepulse.loadgen.domain.ports.outbound.LoadConfigSourcePort;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;

/**
 * Classpath {@code .properties} adapter implementing {@link LoadConfigSourcePort} with runtime
 * overrides via JVM system properties and environment variables.
 *
 * <p>Precedence order: JVM system property &gt; environment variable &gt; classpath properties.
 */
@Slf4j
public final class PropertiesLoadConfigAdapter implements LoadConfigSourcePort {

    private static final String DEFAULT_RESOURCE = "load-profiles.properties";

    private final Properties properties;
    private final Function<String, String> systemPropertyLookup;
    private final Function<String, String> envLookup;

    /** Creates an adapter reading {@code load-profiles.properties} from the classpath. */
    public PropertiesLoadConfigAdapter() {
        this(DEFAULT_RESOURCE, System::getProperty, System::getenv);
    }

    /** Creates an adapter with injectable lookup functions for deterministic testing. */
    public PropertiesLoadConfigAdapter(
            String resourceName,
            Function<String, String> systemPropertyLookup,
            Function<String, String> envLookup) {
        Objects.requireNonNull(resourceName, "resourceName must not be null");
        this.systemPropertyLookup =
                Objects.requireNonNull(
                        systemPropertyLookup, "systemPropertyLookup must not be null");
        this.envLookup = Objects.requireNonNull(envLookup, "envLookup must not be null");
        this.properties = loadClasspathProperties(resourceName);
    }

    @Override
    public Optional<String> findRawValue(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Property key must not be blank");
        }
        Optional<String> sysProp = nonBlank(systemPropertyLookup.apply(key));
        if (sysProp.isPresent()) {
            return sysProp;
        }
        Optional<String> envProp = nonBlank(envLookup.apply(toEnvKey(key)));
        if (envProp.isPresent()) {
            return envProp;
        }
        return nonBlank(properties.getProperty(key));
    }

    @Override
    public String requireRawValue(String key) {
        return findRawValue(key)
                .orElseThrow(
                        () ->
                                new IllegalArgumentException(
                                        "Missing required load configuration property: " + key));
    }

    private static Properties loadClasspathProperties(String resourceName) {
        Properties loaded = new Properties();
        ClassLoader classLoader = PropertiesLoadConfigAdapter.class.getClassLoader();
        try (InputStream stream = classLoader.getResourceAsStream(resourceName)) {
            if (stream == null) {
                throw new IllegalStateException(
                        "Classpath load configuration resource not found: " + resourceName);
            }
            loaded.load(stream);
            log.debug("Loaded {} load-generator properties from {}", loaded.size(), resourceName);
            return loaded;
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "Failed to read load configuration resource: " + resourceName, ex);
        }
    }

    private static Optional<String> nonBlank(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value.trim());
    }

    private static String toEnvKey(String propertyKey) {
        return propertyKey.toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_');
    }
}
