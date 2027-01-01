# Screenshot Stripper — 100% Offline Android APK

Minimal native Android WebView wrapper with:
- **Zero `INTERNET` permission** — works completely offline from the very first launch, even after backing up & reinstalling the APK on a fresh device.
- **Full Share Sheet & "Open with" support** (`ACTION_SEND` + `ACTION_VIEW` for `image/*`, `image/jxl`, `application/octet-stream`, and `*/*`) — works seamlessly with **MiXplorer**.
- **Native JPEG XL (`.jxl`) decoding** via `io.github.awxkee:jxl-coder:2.6.1` (works even if your Android System WebView lacks built-in JXL support).
- **Native Save & Share out** via Android `MediaStore` (`Pictures/ScreenshotStripper`) and `FileProvider`.

## Build the APK in ~2 minutes (no Android Studio needed)

1. Create a new GitHub repository (or a branch) and upload all files in this folder (make sure `.github/workflows/build-apk.yml` is included).
2. Open the **Actions** tab on GitHub and click **Build Offline APK** (it runs automatically on push).
3. Download **`screenshot-stripper-apk`** from the finished run, unzip it, and install `app-release.apk`.

## Optional: even smaller APK

Uncomment `ndk { abiFilters += listOf("arm64-v8a") }` in `app/build.gradle.kts` to strip x86/32-bit native `libjxl` binaries and keep only 64-bit ARM.
