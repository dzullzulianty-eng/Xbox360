# Offline computational photography plan

## Design rule
The camera must not upload frames or photos. All runtime processing must remain on the phone.

## Milestone 0.1 — camera foundation
- CameraX preview and high-quality still capture.
- Continuous camera autofocus/auto exposure from the camera stack.
- Tap-to-focus.
- Front/rear switching and flash modes.
- Save directly into the Android photo gallery.

## Milestone 0.2 — capture-time scene analysis
- Add a low-resolution ImageAnalysis use case.
- Measure scene brightness and motion so the capture pipeline can avoid combining unstable frames.
- Add a short burst path only when motion is low.
- Keep a single-frame path for moving subjects to reduce ghosting.

## Milestone 0.3 — true on-device AI
- Bundle a licensed, quantized LiteRT model in app assets.
- Run inference locally on ARM64.
- Validate model tensor signatures before processing.
- Use CPU as the reliable fallback; enable a GPU delegate only after testing on the device.
- Process the captured image in tiles where necessary to keep memory use controlled.
- Compare output against the original and preserve a non-AI fallback.

## Quality and performance gates
- Do not label classical sharpening as AI.
- Do not claim native 4K capture if the camera does not expose a 4K stream.
- AI upscaling to 3840x2160 is reconstructed output, not native sensor detail.
- Reject model settings that create halos, waxy skin, repeated textures, or unstable colors.
- Measure capture-to-save latency, memory use, and device temperature on the Redmi 10.
