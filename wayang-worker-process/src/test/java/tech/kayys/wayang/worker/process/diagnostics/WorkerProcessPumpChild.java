package tech.kayys.wayang.worker.process.diagnostics;

/** Child fixture used by the process-pump integration test. */
public final class WorkerProcessPumpChild {
    private WorkerProcessPumpChild() {
    }

    public static void main(String[] args) throws Exception {
        System.out.println("{\"type\":\"READY\"}");
        System.out.println("{\"type\":\"RESULT\"}");
        System.out.flush();

        byte[] noise = new byte[8192];
        for (int i = 0; i < 128; i++) {
            System.err.write(noise);
        }
        System.err.flush();
    }
}
