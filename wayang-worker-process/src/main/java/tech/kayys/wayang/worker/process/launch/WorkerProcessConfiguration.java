package tech.kayys.wayang.worker.process.launch;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable, operator-supplied configuration for one local worker process.
 *
 * <p>The launcher starts exactly the executable and arguments supplied here.
 * It never invokes a shell and does not inherit the parent environment.</p>
 */
public record WorkerProcessConfiguration(
        Path executable,
        List<String> arguments,
        Path workingDirectory,
        Map<String, String> environment,
        Duration startupTimeout,
        Duration invocationTimeout,
        Duration cancellationGracePeriod,
        Duration drainTimeout,
        Duration terminationTimeout,
        int maxFrameBytes,
        int maxStderrBytes) {

    public WorkerProcessConfiguration {
        Objects.requireNonNull(executable, "executable");
        if (!executable.isAbsolute()) {
            throw new IllegalArgumentException("executable must be an absolute path");
        }
        executable = executable.normalize();
        arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        arguments.forEach(value -> {
            Objects.requireNonNull(value, "argument");
            rejectNul(value, "argument");
        });
        if (workingDirectory != null) {
            if (!workingDirectory.isAbsolute()) {
                throw new IllegalArgumentException("workingDirectory must be absolute");
            }
            workingDirectory = workingDirectory.normalize();
        }
        environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
        environment.forEach((key, value) -> {
            Objects.requireNonNull(key, "environment key");
            Objects.requireNonNull(value, "environment value");
            if (key.isBlank() || key.indexOf('=') >= 0) {
                throw new IllegalArgumentException("invalid environment key");
            }
            rejectNul(key, "environment key");
            rejectNul(value, "environment value");
        });
        requirePositive(startupTimeout, "startupTimeout");
        requirePositive(invocationTimeout, "invocationTimeout");
        requireNonNegative(cancellationGracePeriod, "cancellationGracePeriod");
        requirePositive(drainTimeout, "drainTimeout");
        requirePositive(terminationTimeout, "terminationTimeout");
        if (maxFrameBytes < 2) {
            throw new IllegalArgumentException("maxFrameBytes must be at least 2");
        }
        if (maxStderrBytes < 0) {
            throw new IllegalArgumentException("maxStderrBytes must not be negative");
        }
    }

    private static void requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }

    private static void requireNonNegative(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
    }

    private static void rejectNul(String value, String name) {
        if (value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(name + " must not contain NUL");
        }
    }
}
