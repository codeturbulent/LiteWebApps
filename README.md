# LiteWebApps

A lightweight, customizable Material 3 Android app that lets you maintain a catalog of websites and launch each one in its own **enclosed, isolated web app environment**.

## Key Features

- **Material 3 UI + Dynamic Color (Material You)**: Adaptive light/dark/system themes, tonal surfaces, filter chips, search, and Grid or List catalog layouts.
- **Enclosed Separate Environments**:
  - Uses AndroidX WebKit `ProfileStore` + `WebViewCompat.setProfile` so each web app gets its own isolated Chromium storage sandbox (cookies, `localStorage`, IndexedDB, cache, ServiceWorkers).
  - Run multiple independent accounts (e.g., Work + Personal) side-by-side without data mixing, and clear an individual app's data without affecting others.
  - Opens each app as its own separate task in Android Recents (`documentLaunchMode="intoExisting"`) and supports Home Screen shortcut pinning.
- **Full Website Access (Per-App Controls)**:
  - Camera, Microphone, and Geolocation runtime permissions
  - File uploads (`onShowFileChooser`) and authenticated `DownloadManager` downloads
  - Popup / `target="_blank"` dialog windows sharing the app's enclosed profile (supports OAuth flows)
  - Fullscreen HTML5 video, HTTP Auth prompt, and explicit SSL warning prompt
- **Customizable & Lightweight**:
  - Per-app Desktop Mode, Custom User-Agent, Text Zoom (`50%–200%`), Force Dark Web Content, Immersive Fullscreen, Bottom Nav Bar toggle, Pull-to-Refresh, External Link behavior, Custom CSS & JS injection.
  - Built-in lightweight O(1) host-suffix Ad & Tracker blocker + user-editable custom blocklist.
  - JSON Catalog Export / Import backup.
  - Zero bloated dependencies (pure Android Views + Material 3 + AndroidX WebKit, R8 minification & resource shrinking enabled).

## GitHub Actions APK Build

Every push to `main` (or manual workflow run) compiles both `app-release.apk` and `app-debug.apk` and uploads them as GitHub Actions workflow artifacts. Pushing a tag like `v1.0.0` automatically creates a GitHub Release with the compiled APKs attached.
