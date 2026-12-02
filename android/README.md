# Clash Nyanpasu for Android

This directory contains the native Android client being developed alongside the
existing desktop application. It is an independent Kotlin/Jetpack Compose app;
the Tauri desktop frontend and backend are not modified.

## Current status

- [x] Standalone Gradle project
- [x] Jetpack Compose / Material 3 mobile shell
- [x] Bottom navigation: Home, Profiles, Traffic, Settings
- [x] Import a local YAML file through Android's Storage Access Framework
- [x] Store imported files in the app-private `files/profiles` directory
- [x] Android `VpnService` declaration and lifecycle entry point
- [ ] Mihomo Android native library integration
- [ ] TUN file descriptor hand-off and socket protection
- [ ] Mihomo REST API client and runtime state
- [ ] Profile parsing, validation, activation and subscription updates
- [ ] Proxy group selection and connection inspection

## Build

Open this directory in Android Studio, or run:

```bash
gradle :app:assembleDebug
```

Requirements: JDK 17 and Android SDK Platform 36.

The VPN connect control is intentionally disabled until the Mihomo bridge and
TUN lifecycle are implemented. Imported YAML files are stored locally but are
not yet validated or activated.
