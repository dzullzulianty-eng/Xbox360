# Offline AI camera pipeline

## Capture path

1. CameraX captures a high-quality JPEG to app cache.
2. When AI is enabled, the app loads the bundled Real-ESRGAN General x4v3 model through LiteRT.
3. The JPEG is decoded with a bounded pixel budget and EXIF orientation is applied.
4. The source is resized to a working long edge of at most 960 pixels.
5. A 128x128 RGB tile is sent to the model. A 16-pixel border provides context; the central 96x96 area is copied to the output.
6. Each tile produces 512x512 RGB output. The resulting image has 4x dimensions and a long edge of up to 3840 pixels.
7. The resized sensor image is blended back at 28% opacity to temper generated texture and preserve original color/layout.
8. The AI image is saved to Pictures/AI Camera. The temporary capture file is deleted.

When AI is disabled, the captured JPEG is copied directly to the gallery.

## Runtime guarantees

- The app does not declare Internet permission.
- Model inference uses LiteRT CPU with three threads; no GPU delegate is assumed.
- The model tensor shapes and data types are checked before inference.
- Model-load or inference failures preserve the original JPEG when possible.
- The model is loaded lazily on the first AI capture, not on camera preview startup.
- The interpreter is reused across captures and closed with the camera worker.

## Quality/performance limits

- Real-ESRGAN reconstructs plausible detail; it cannot recover facts that the sensor never captured.
- AI output is a 4x reconstruction from the bounded working image, not native 4K sensor capture.
- A 4K-class output is produced while preserving source aspect ratio; output dimensions depend on the source aspect ratio.
- The CPU runtime may take several seconds or longer on Helio G88. This implementation must be measured on the target phone before latency, temperature, and photo quality can be certified.
- GPU acceleration, burst alignment, deblur-specific models, and live preview inference are future work and must not be labelled active until implemented and tested.
