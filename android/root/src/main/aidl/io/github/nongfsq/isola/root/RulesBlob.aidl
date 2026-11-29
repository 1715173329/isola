package io.github.nongfsq.isola.root;

// The rule file read by java.io in the root process. No shell (ADR-0001 readRules()).
parcelable RulesBlob {
    boolean exists;
    byte[] bytes;
    // sha256 of bytes in lower-case hex, or "none" when the file is missing.
    String sha256;
    // Set when the file exists but could not be read.
    @nullable String error;
}
