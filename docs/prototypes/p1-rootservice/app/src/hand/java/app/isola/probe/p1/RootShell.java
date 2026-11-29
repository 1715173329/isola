package app.isola.probe.p1;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** A persistent root shell (stand-in for libsu's main shell). One command at a time. */
final class RootShell {
    private final Process proc;
    private final OutputStream in;
    private final BufferedReader out;
    private int seq;

    RootShell() throws Exception {
        proc = new ProcessBuilder("su", "--mount-master").redirectErrorStream(true).start();
        in = proc.getOutputStream();
        out = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8));
        String id = run("id -u").trim();
        if (!id.equals("0")) throw new IllegalStateException("su shell is not root: " + id);
    }

    /** Runs cmd; returns its stdout+stderr. */
    synchronized String run(String cmd) throws Exception {
        String marker = "__P1_END_" + (++seq) + "__";
        in.write((cmd + "\necho " + marker + "\n").getBytes(StandardCharsets.UTF_8));
        in.flush();
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = out.readLine()) != null) {
            if (line.equals(marker)) return sb.toString();
            sb.append(line).append('\n');
        }
        throw new IllegalStateException("root shell closed");
    }
}
