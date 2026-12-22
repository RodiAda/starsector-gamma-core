package rodada.statedump.reflect;

import java.io.File;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;

public final class Proc {
    private static Process process;
    private static OutputStream keepAlive;

    private Proc() {
    }

    public static String start(List<String> cmd, Map<String, String> env, String dir, String log) {
        if (process != null && process.isAlive()) return "already running";
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.environment().putAll(env);
            pb.directory(new File(dir));
            pb.redirectErrorStream(true);
            pb.redirectOutput(ProcessBuilder.Redirect.to(new File(log)));
            process = pb.start();
            keepAlive = process.getOutputStream();
            return null;
        } catch (Throwable t) {
            return String.valueOf(t);
        }
    }

    public static boolean alive() {
        return process != null && process.isAlive();
    }

    public static void stop() {
        try {
            if (keepAlive != null) keepAlive.close();
        } catch (Throwable ignored) {
        }
        if (process != null) process.destroy();
        process = null;
        keepAlive = null;
    }

    public static boolean exists(String path) {
        return new File(path).exists();
    }
}
