package tech.kayys.wayang.worker.process.launch;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class WorkerProcessLauncherTest {
    @Test
    void launchesExplicitExecutableWithoutShellAndWithExplicitEnvironment() throws Exception {
        Path javaExecutable = Path.of(System.getProperty("java.home"), "bin",
                isWindows() ? "java.exe" : "java").toAbsolutePath();
        var configuration = new WorkerProcessConfiguration(
                javaExecutable,
                List.of("-version"),
                null,
                Map.of("LANG", "C"),
                Duration.ofSeconds(5),
                Duration.ofSeconds(10),
                Duration.ofMillis(200),
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                4096,
                1024);

        Process process = new WorkerProcessLauncher().launch(configuration);
        assertTrue(process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(0, process.exitValue());
        assertNotNull(process.getErrorStream());
        assertNotNull(process.getInputStream());
        assertNotNull(process.getOutputStream());
    }

    @Test
    void rejectsRelativeExecutableAndInvalidTimeout() {
        assertThrows(IllegalArgumentException.class, () -> configuration(Path.of("java")));
        assertThrows(IllegalArgumentException.class,
                () -> new WorkerProcessConfiguration(Path.of("/bin/true"), List.of(), null, Map.of(),
                        Duration.ZERO, Duration.ofSeconds(1), Duration.ZERO,
                        Duration.ofSeconds(1), Duration.ofSeconds(1), 64, 64));
    }

    @Test
    void rejectsNulInArgumentsAndEnvironment() {
        assertThrows(IllegalArgumentException.class,
                () -> new WorkerProcessConfiguration(Path.of("/bin/true"), List.of("bad\0arg"), null, Map.of(),
                        Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ZERO,
                        Duration.ofSeconds(1), Duration.ofSeconds(1), 64, 64));
        assertThrows(IllegalArgumentException.class,
                () -> new WorkerProcessConfiguration(Path.of("/bin/true"), List.of(), null, Map.of("X", "bad\0value"),
                        Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ZERO,
                        Duration.ofSeconds(1), Duration.ofSeconds(1), 64, 64));
    }

    private static WorkerProcessConfiguration configuration(Path executable) {
        return new WorkerProcessConfiguration(executable, List.of(), null, Map.of(),
                Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ZERO,
                Duration.ofSeconds(1), Duration.ofSeconds(1), 64, 64);
    }

    private static boolean isWindows() {
        return System.getProperty("os.name").toLowerCase().contains("win");
    }
}
