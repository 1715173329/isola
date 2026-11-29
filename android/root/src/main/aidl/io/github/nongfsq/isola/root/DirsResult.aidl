package io.github.nongfsq.isola.root;

// listDirs(): `sirm.sh dirs` as a parcel (sirm-contract §5), read by java.io in the root process.
parcelable DirsResult {
    const int OK = 0;
    // MISSING=1: the folder isn't there.
    const int MISSING = 1;
    // The path or depth was refused before anything was read; reason says why.
    const int REFUSED = 2;

    int status;
    // OK: one entry per folder, relative to the listed path, sorted; children[i] says whether
    // paths[i] has a subfolder that isn't hidden.
    String[] paths;
    boolean[] children;
    @nullable String reason;
    // Wall time in the root process, in microseconds.
    long micros;
}
