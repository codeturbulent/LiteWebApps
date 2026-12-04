# WebRift

### Every web app in its own dimension.

**WebRift** is a lightweight, customizable Material 3 Android launcher that turns websites into focused apps—with isolated storage, independent identities, and per-site controls.

[![Android CI](https://github.com/codeturbulent/WebRift/actions/workflows/build-apk.yml/badge.svg)](https://github.com/codeturbulent/WebRift/actions/workflows/build-apk.yml)
[![Latest release](https://img.shields.io/github/v/release/codeturbulent/WebRift?display_name=tag)](https://github.com/codeturbulent/WebRift/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)

[Download the latest APK](https://github.com/codeturbulent/WebRift/releases/latest)

## Why WebRift?

Most web-app wrappers share one browser profile. WebRift uses AndroidX WebKit profiles so each app can have its own cookies, local storage, IndexedDB, cache, and service workers. Run work and personal accounts side by side, lock sensitive apps with biometrics, and keep one app's data from leaking into another's.

## Features

- **Isolated web apps:** AndroidX `ProfileStore` and `WebViewCompat.setProfile` provide per-app Chromium storage environments.
- **Biometric access control:** Require device authentication before opening selected apps.
- **Per-app behavior:** Desktop mode, custom user agents, text zoom, forced dark mode, immersive fullscreen, pull-to-refresh, external-link rules, and custom CSS/JS.
- **Complete web capabilities:** Camera, microphone, geolocation, uploads, downloads, popup/OAuth flows, HTTP authentication, and fullscreen video.
- **Focused and lightweight:** Material 3 dynamic color, Grid/List layouts, search, filter chips, home-screen shortcuts, and separate Recents tasks.
- **Tracker blocking:** Cached host-suffix blocking with an editable custom blocklist.
- **Portable catalog:** JSON export and import for backup or migration.
- **Efficient release builds:** R8 minification and resource shrinking.

## Install

1. Download the latest APK from [GitHub Releases](https://github.com/codeturbulent/WebRift/releases/latest).
2. Allow installation from your browser or file manager if Android asks.
3. Open the APK and install it.

Debug and release artifacts are also produced by the Android CI workflow.

## Build from source

Requirements: JDK 17 and a recent Android SDK.

```bash
git clone https://github.com/codeturbulent/WebRift.git
cd WebRift
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`.

## Architecture

- **Language:** Kotlin
- **UI:** Android Views, ViewBinding, Material 3
- **Web layer:** AndroidX WebKit with per-app profiles
- **Security:** BiometricPrompt and isolated Chromium storage
- **Build:** Gradle version catalogs, R8, GitHub Actions
- **Compatibility:** Android 8.0/API 26 and above

The application ID remains `com.litewebapps.app` to preserve update compatibility for existing installations.

## Release signing

For production distribution, configure your own upload/signing key and keep it private. Do not rely on generated or debug signing material for a long-lived release identity. See `.github/workflows/build-apk.yml` for the CI signing inputs.

## Privacy

WebRift does not require an account or an application-owned backend. Web content is loaded from the sites you add, subject to those sites' own policies. Tracker blocking and storage isolation reduce cross-site exposure but do not make untrusted websites safe by default.

## License

No license file has been declared yet. Add a license before redistributing or accepting external contributions.