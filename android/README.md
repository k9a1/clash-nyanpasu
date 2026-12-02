# Clash Nyanpasu for Android

This directory contains the native Android client being developed alongside the
existing desktop application. It is an independent Kotlin/Jetpack Compose app;
the Tauri desktop frontend and backend are not modified.

## Current status

- [x] Standalone Gradle project
- [x] Jetpack Compose / Material 3 mobile shell
- [x] Bottom navigation: Home, Profiles, Traffic, Settings
- [x] Import and manage multiple local YAML profiles
- [x] Store profiles in app-private storage
- [x] Add HTTP(S) subscription URLs and download Mihomo YAML configurations
- [x] Refresh and remove subscription profiles
- [x] Select an active profile
- [x] App icon, dark/light window theme, notification Disconnect action
- [x] Persist DNS, TUN MTU, IPv6 and VPN bypass settings
- [x] Pinned Mihomo Android JNI bridge (v0.3.14 / mihomo v1.19.34)
- [x] SHA-256 verification of the downloaded native AAR
- [x] Android VPN permission flow and foreground VpnService
- [x] Initialize Mihomo, apply the imported profile and hand off the TUN fd
- [x] Report actual TUN startup failures back to the UI
- [x] Live connection state, speed, totals and a 60 s traffic graph
- [ ] Proxy group selection, delay tests and connection inspection
- [ ] Subscription-provider-specific formats and authentication flows
- [ ] Validate configuration with Mihomo before activating it
- [ ] Profile list polish and subscription update scheduling

## Mihomo bridge

The app consumes the pinned
[libmihomo-android v0.3.14](https://github.com/oviron/libmihomo-android/releases/tag/v0.3.14)
AAR. Gradle downloads it during dependency resolution and verifies its SHA-256
before using it. The bridge bundles mihomo v1.19.34 and supports
`arm64-v8a`, `armeabi-v7a` and `x86_64`.

The VPN service copies the selected YAML to its private Mihomo home directory,
initializes the core, establishes an Android TUN interface, and transfers the
detached file descriptor to the bridge. The bridge owns and closes that fd when
the tunnel stops.

## Build

Open the `android/` directory in Android Studio, or run:

```bash
gradle :app:assembleDebug
```

Requirements: JDK 17, Android SDK Platform 36 and Gradle 8.13 or newer.
The first build downloads the pinned native AAR (about 45 MB) and verifies its
SHA-256 checksum. Release APKs (per ABI + universal) come from `gradle :app:assembleRelease`; set
`NYANPASU_KEYSTORE`, `NYANPASU_KEYSTORE_PASSWORD`, `NYANPASU_KEY_ALIAS` and
`NYANPASU_KEY_PASSWORD` to sign with your own key, otherwise the debug key is used.

**Status:** the code has not been compiled or run on a device yet (the sandbox it was
written in cannot reach Google's Maven). Push it and let the `Android build` workflow
be the first compile; report any errors it prints.
