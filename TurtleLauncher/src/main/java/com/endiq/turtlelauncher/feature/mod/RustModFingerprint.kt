package com.endiq.turtlelauncher.feature.mod

import java.io.File

/** Optional arm64 Rust implementation for the sampled fingerprint used by [ModScanCache]. */
object RustModFingerprint {
    @Volatile
    private var libraryLoaded = false

    @Volatile
    private var libraryUnavailable = false

    /** True after the lazy load has established that this ABI cannot run the Rust helper. */
    fun isLibraryUnavailable(): Boolean = libraryUnavailable

    /** Returns null when the native library is absent or cannot read this file. */
    @JvmStatic
    fun fingerprint(file: File): String? {
        if (libraryUnavailable) return null
        return try {
            if (!libraryLoaded) {
                synchronized(this) {
                    if (!libraryLoaded && !libraryUnavailable) {
                        try {
                            System.loadLibrary("turtlelauncher_rust")
                            libraryLoaded = true
                        } catch (_: UnsatisfiedLinkError) {
                            libraryUnavailable = true
                        } catch (_: SecurityException) {
                            libraryUnavailable = true
                        }
                    }
                }
            }
            if (!libraryLoaded) return null
            RustModFingerprintNative.fingerprintNative(file.absolutePath).takeIf { it.isNotEmpty() }
        } catch (_: UnsatisfiedLinkError) {
            libraryUnavailable = true
            null
        } catch (_: Throwable) {
            null
        }
    }

}
