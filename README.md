# AI Camera

Android camera application with automatic offline AI photo enhancement.

## Target device
- First validation target: Xiaomi Redmi 10 (21121119SG), Android 13, Helio G88.
- Source language: Java.
- Camera framework: CameraX.
- On-device inference: LiteRT Interpreter CPU runtime.
- Minimum Android: Android 10 (API 29).
- No network permission is requested by the installed app.

## Camera features
- Live camera preview and rear/front switching.
- Tap-to-focus and automatic exposure.
- Flash Auto / On / Off.
- **AI ON by default**: each captured JPEG is processed locally before it is saved.
- AI OFF mode saves the original JPEG without inference.
- If AI processing fails, the original photo is saved as a fallback.

## Offline AI model
- Model: Real-ESRGAN General x4v3.
- Model file: `real_esrgan_x4v3.tflite` (about 4.7 MB).
- Input tensor: `[1, 128, 128, 3]`, float32 RGB normalized to 0..1.
- Output tensor: `[1, 512, 512, 3]`, float32 RGB normalized to 0..1.
- Large camera photos are resized to a bounded working image and processed in overlapping-context tiles.
- The reconstructed output has up to 3840 pixels on its long edge; it is AI-upscaled output, not native sensor 4K detail.
- A small portion of the resized camera image is blended back to preserve natural color and original structure.
- CPU execution uses three LiteRT threads for the first stable implementation. GPU acceleration is not enabled until it is tested on the Mali GPU.

### Model packaging
The model is fetched during the Gradle build from the upstream release and packaged into the APK:
`https://github.com/john-rocky/LiteRT-Models/releases/download/v1/real_esrgan_x4v3.tflite`

Run:
```bash
gradle --no-daemon :app:assembleDebug
```

The first build needs internet access to retrieve dependencies and the model. The installed application performs photo inference fully offline. The model is stored uncompressed in APK assets for memory-mapped loading.

## Build
GitHub Actions builds the debug APK on pushes to `main` and uploads `AI-Camera-Debug-APK`.

## Privacy
The camera app does not request Internet permission, account access, or analytics. Captured photos and model inference stay on the device.
