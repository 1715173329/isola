package app.isola.probe.p1;

import android.os.Process;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.MessageDigest;

/** The probe's Binder object. Runs in the root process (either root path). */
public class RootImpl extends IProbe.Stub {
    static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toByteArray();
    }

    @Override public long ping(long x) { return x + 1; }

    @Override public byte[] payload(int n) { return new byte[n]; }

    @Override public int pid() { return Process.myPid(); }

    @Override public boolean canExec(String path) { return new File(path).canExecute(); }

    @Override public String exec(String[] argv) {
        long t0 = System.nanoTime();
        try {
            java.lang.Process pr = new ProcessBuilder(argv).start();
            pr.getOutputStream().close();
            final byte[][] err = new byte[1][];
            Thread te = new Thread(() -> {
                try { err[0] = readAll(pr.getErrorStream()); } catch (Exception e) { err[0] = new byte[0]; }
            });
            te.start();
            byte[] out = readAll(pr.getInputStream());
            int rc = pr.waitFor();
            te.join();
            long ns = System.nanoTime() - t0;
            return "rc=" + rc + " ns=" + ns + " out=" + out.length + " err=" + err[0].length + "\n" + new String(out);
        } catch (Exception e) {
            return "rc=-1 ns=" + (System.nanoTime() - t0) + " out=0 err=0\n" + e;
        }
    }

    @Override public String readSha(String path) {
        long t0 = System.nanoTime();
        try (FileInputStream in = new FileInputStream(path)) {
            byte[] b = readAll(in);
            byte[] d = MessageDigest.getInstance("SHA-256").digest(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x));
            return "sha=" + sb + " bytes=" + b.length + " ns=" + (System.nanoTime() - t0);
        } catch (Exception e) {
            return "sha=none bytes=0 ns=" + (System.nanoTime() - t0) + " error=" + e.getClass().getSimpleName();
        }
    }

    @Override public void exit() {
        new Thread(() -> System.exit(0)).start();
    }
}
