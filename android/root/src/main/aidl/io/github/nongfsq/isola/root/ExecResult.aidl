package io.github.nongfsq.isola.root;

// One process run as root: its exit code and raw output. The bytes cross Binder as
// they are, so there is no quoting or encoding layer (ADR-0002 decision 1).
parcelable ExecResult {
    int exit;
    byte[] stdout;
    byte[] stderr;
    // Wall time in the root process, in microseconds.
    long micros;
}
