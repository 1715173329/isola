package app.isola.probe.p1;

// Probe-only interface. Not the ADR's root service interface.
interface IProbe {
    long ping(long x);
    byte[] payload(int n);
    int pid();
    boolean canExec(String path);
    // Runs argv with ProcessBuilder as root. First line: "rc=<n> ns=<in-service ns> out=<bytes> err=<bytes>", then stdout.
    String exec(in String[] argv);
    // readRules() stand-in: read the file and sha256 it by java.io. Returns "sha=<hex> bytes=<n> ns=<n>"; the bytes stay in the root process.
    String readSha(String path);
    // Ends the root process (used to restart it).
    oneway void exit();
}
