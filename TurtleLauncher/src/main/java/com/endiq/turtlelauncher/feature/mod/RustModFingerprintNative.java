package com.endiq.turtlelauncher.feature.mod;

/** JNI declarations for the optional Rust sampled-file fingerprint. */
public final class RustModFingerprintNative {
    private RustModFingerprintNative() {}

    public static native String fingerprintNative(String path);
}
