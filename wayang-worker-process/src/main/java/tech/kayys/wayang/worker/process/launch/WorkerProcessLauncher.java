package tech.kayys.wayang.worker.process.launch;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Starts a worker using an explicit executable and argument vector.
 *
 * <p>The environment is cleared before the configured allowlisted entries are
 * applied. Standard input, output and error remain separate pipes for the
 * session supervisor to own.</p>
 */
public final class WorkerProcessLauncher {

    public Process launch(WorkerProcessConfiguration configuration) throws WorkerProcessLaunchException {
        Objects.requireNonNull(configuration, "configuration");

        List<String> command = new ArrayList<>(configuration.arguments().size() + 1);
        command.add(configuration.executable().toString());
        command.addAll(configuration.arguments());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        if (configuration.workingDirectory() != null) {
            builder.directory(configuration.workingDirectory().toFile());
        }
        builder.environment().clear();
        builder.environment().putAll(configuration.environment());

        try {
            return builder.start();
        } catch (IOException e) {
            throw new WorkerProcessLaunchException("Unable to start configured worker executable", e);
        }
    }
}
