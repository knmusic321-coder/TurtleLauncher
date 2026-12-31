# Optional Rust mod fingerprint

The launcher can use a small Rust `cdylib` to fingerprint mod JAR files while populating the
existing mod-scan cache. It does not load Minecraft, a mod loader, mods, or renderer code into the
launcher process.

## Build

Android builds run `cargo ndk` from `TurtleLauncher/src/main/rust` and package the result as
`lib/arm64-v8a/libturtlelauncher_rust.so`. The build requires Rust stable with the
`aarch64-linux-android` target, `cargo-ndk`, and Android NDK `27.2.12479018` available through
`ANDROID_NDK_HOME`. CI provisions these prerequisites. Other Android ABIs do not package the Rust
library and keep using Kotlin.

## Enable and measure

Both **Cache mod scans** and **Rust mod fingerprint (arm64)** in Settings → Launch performance
must be enabled. Both settings default off. When Rust is absent or fails, the scan automatically
uses its Kotlin SHA-256 fallback.

On cache misses, `ModScanCache` logs each fingerprint's engine and elapsed milliseconds. The cache
records which engine produced each fingerprint, so changing the Rust switch forces a fresh fingerprint
pass on the next scan. To compare on a device, use the same mod folder and compare the Java and Rust
log lines; the first Rust call includes lazy library-load overhead. These timings cover
only the sampled fingerprint operation, not Minecraft startup or mod initialization. No speedup is
assumed until measured on the target device. The Rust FNV-1a value is a local cache diagnostic, not
an integrity/security check; it samples file size and the first/last 16 KiB.
