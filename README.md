# AI Camera

An Android camera application focused on automatic, fully on-device computational photography.

## Current target
- Device for first validation: Xiaomi Redmi 10 (21121119SG), Android 13.
- Language: Java.
- Camera stack: CameraX with Camera2-backed controls.
- Minimum Android version: Android 10 (API 29).
- No cloud upload, account, analytics SDK, or network permission is included.

## Current milestone
The first milestone establishes a working camera foundation:
- Live camera preview.
- Rear/front camera switching when available.
- Tap-to-focus and camera auto exposure.
- High-quality still capture saved to the system photo gallery.
- Flash mode selector.
- GitHub Actions debug APK build.

**AI image reconstruction is not claimed as complete in this starter milestone.** The next milestone adds a real, bundled LiteRT model and validates its input/output shape and performance on the target phone. A model must be included and run locally before the feature can be called AI enhancement.

## Build
Open the project in Android Studio, or run:

```bash
gradle --no-daemon :app:assembleDebug
```

The GitHub Actions workflow builds and uploads the debug APK on pushes to `main`.

## Privacy
Camera frames and saved photos stay on the device. The app does not request Internet permission.
