# Camera AI02

Android camera application with natural, fully offline AI photo enhancement and an in-app photo album.

## Target device
- First validation target: Xiaomi Redmi 10 (21121119SG), Android 13, Helio G88 (ARM64-only APK).
- Source language: Java.
- Camera framework: CameraX.
- On-device image model: LiteRT CPU runtime.
- On-device face protection: bundled Google ML Kit face detection.
- Minimum Android: Android 10 (API 29).
- The installed app does not request Internet permission.

## Camera features
- Live camera preview, rear/front switching, tap-to-focus, and automatic exposure.
- Flash Auto / On / Off.
- Captures are written to the public `Pictures/AI Camera` album through MediaStore; a photo becomes visible only after both output streams are closed and the pending row is published.
- The in-app gallery lists the app's own album and opens bounded thumbnails/previews without delegating to an external gallery app.
- Failed captures remain in private recovery storage and are retried on the next app launch.
- **AI ON by default**: each captured JPEG is enhanced locally before saving.
- AI OFF mode saves the original JPEG without enhancement.
- If AI inference or face detection fails, the original photo is saved as a fallback.

## Digital camera effects
- Photo profiles: Natural, Vivid, Portrait, Warm, Cool, and Monochrome.
- The selected profile is remembered and applied to the saved photo, not only to the live preview.
- Profiles work with AI ON and AI OFF. AI OFF decodes the original photo at full resolution up to a 24-megapixel memory budget; very large originals are safely sampled down when needed.
- A mild, thresholded edge-crispness pass avoids sharpening flat areas/noise. Processing uses a few scanlines in place instead of allocating another full-frame bitmap.
- Portrait is a restrained color/tone profile only: no face smoothing, reshaping, or synthetic facial detail.

## Natural face protection
- ML Kit face detection uses the **bundled** dependency `com.google.mlkit:face-detection:16.1.7`.
- No Google Play Services model download is required at runtime.
- Faces are detected on the reduced working image.
- The detected face/head region is mapped back to the full decoded camera image.
- The original camera pixels are resized and softly composited into the final output **after** the AI pass.
- Real-ESRGAN does not generate, reshape, beautify, replace, or reconstruct pixels inside detected face regions.
- The feathered boundary avoids a hard rectangle around protected faces.
- Very small, heavily occluded, or out-of-focus faces can be missed by any face detector. If face detection itself errors or times out, the AI pass is skipped and the original image is preserved.

## Offline AI image enhancement
- Model: Real-ESRGAN General x4v3.
- Model file: `real_esrgan_x4v3.tflite` (about 4.7 MB).
- Input tensor: `[1, 128, 128, 3]`, float32 RGB normalized to 0..1.
- Output tensor: `[1, 512, 512, 3]`, float32 RGB normalized to 0..1.
- Large camera photos are processed in overlapping-context tiles.
- The AI image receives a subtle 4% saturation adjustment and is blended with 28% of the reduced original image for more natural color.
- The reconstructed output has up to 3840 pixels on its long edge. Low-resolution source photos are not enlarged before inference. It is AI-upscaled output, not native sensor 4K detail.
- JPEG decoding is bounded to approximately 4 megapixels to reduce peak memory usage on mid-range phones.
- CPU execution uses three LiteRT threads. GPU acceleration is not enabled until it is tested on the Mali GPU.

### Model packaging
The Real-ESRGAN model is fetched and SHA-256 verified during the Gradle build:
`https://github.com/john-rocky/LiteRT-Models/releases/download/v1/real_esrgan_x4v3.tflite`

Run:
```bash
gradle --no-daemon :app:assembleDebug
```

The first build needs internet access to retrieve dependencies and the Real-ESRGAN model. The installed application performs face detection and photo inference fully offline.

## Build
GitHub Actions builds the debug APK on pushes to `main` and uploads `AI-Camera-Debug-APK`.

## Privacy
The camera app does not request Internet permission, account access, or analytics. Camera images, face detection, and AI enhancement stay on the device.
