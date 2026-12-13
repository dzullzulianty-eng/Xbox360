# Offline AI camera pipeline

## Capture path

1. CameraX captures a high-quality JPEG into the app-private `files/pending_photos` recovery directory.
2. When AI is enabled, the image is decoded with a tested power-of-two sample size to keep the bitmap at or below approximately 4 megapixels; EXIF orientation is then applied.
3. The source is reduced only when its long edge exceeds 960 pixels. Smaller images are not pre-upscaled; the working long edge is therefore at most 960 pixels.
4. Bundled ML Kit face detection runs locally on this working bitmap using accurate face-box mode.
5. A 128x128 RGB tile is sent to Real-ESRGAN. A 16-pixel border provides context; the central 96x96 area is copied to the output.
6. Each tile produces 512x512 RGB output. The result has 4x working dimensions and a long edge of up to 3840 pixels.
7. The AI output receives a subtle 4% saturation adjustment and 28% of the working camera image is blended back for natural color and composition.
8. Each detected face box is expanded to include surrounding head/cheek area, mapped back into the full decoded camera source, and upscaled from those original pixels. A feathered mask composites this region into the final image **after** AI reconstruction.
9. The AI image is written to a pending MediaStore item in `Pictures/AI Camera`. The output stream is closed first, then `IS_PENDING` is cleared and the row is queried to verify publication. Only after a successful save is the private capture file deleted.

When AI is disabled, the captured JPEG is copied directly to the same MediaStore album using the same close-then-publish sequence.\n\nThe in-app gallery queries only this app-owned album and loads bounded thumbnails/previews on worker threads; it does not launch an external gallery activity. If both AI processing and the first save attempt fail, the original capture remains in private recovery storage and is retried on the next app launch.

## Digital camera finishing profiles

After AI reconstruction (or after bounded full-resolution JPEG decode when AI is OFF), Camera AI02 applies the selected photo profile before saving:

- **Natural**: restrained contrast, color balance, and edge crispness for everyday photos.
- **Vivid**: stronger but bounded color separation and contrast.
- **Portrait**: softer contrast, slightly warmer exposure, and reduced sharpening; it does not smooth or reshape faces.
- **Warm / Cool**: subtle white-balance-style color shifts.
- **B&W**: monochrome conversion with a modest contrast lift.

The currently selected profile is persisted locally and captured with the shutter action. Processing walks the bitmap a row at a time using four scanlines, so it does not allocate a full-size secondary pixel buffer. AI-OFF decoding keeps ordinary 12 MP photos at source resolution and bounds unusually large inputs to about 16 MP to protect memory. If filtered decoding fails, the original JPEG remains available for a raw gallery fallback.

## Face identity protection

- Uses the bundled `com.google.mlkit:face-detection:16.1.7` dependency.
- The detector model is part of the application package; it does not need a first-run model download from Google Play Services.
- The AI model does not generate pixels inside detected face/head protection regions.
- Original face pixels are sampled from the full decoded camera image, not from the reduced AI working image.
- A feathered edge joins the untouched face region to the AI-enhanced surrounding scene.
- If face detection fails or times out, AI enhancement is aborted so the caller can save the original JPEG.
- Extremely small, occluded, profile, or out-of-focus faces may not be detected. Device testing is required to assess the detector on real captures.

## Runtime guarantees

- The installed app does not declare Internet permission.
- Real-ESRGAN inference uses LiteRT CPU with three threads; no GPU delegate is assumed.
- Model tensor shapes and data types are checked before inference.
- Model-load, face-detection, or inference failures preserve the original JPEG when possible.\n- Capture files are deleted only after a successfully published MediaStore item; failed saves keep the only source copy for next-launch recovery.
- The interpreter and face detector are loaded lazily on the first AI capture and reused.
- Both on-device processors are closed with the camera worker.

## Quality and performance limits

- Real-ESRGAN reconstructs plausible detail; it cannot recover facts that the sensor never captured.
- AI output is a 4x reconstruction from the bounded working image, not native 4K sensor capture.
- A 4K-class output is produced while preserving source aspect ratio; output dimensions depend on the source aspect ratio.
- Detected faces are protected from AI reconstruction, but ordinary interpolation is still needed to scale them to output dimensions.
- The CPU runtime may take several seconds or longer on Helio G88. Latency, memory, temperature, and photo quality must be measured on the target phone.
- GPU acceleration, burst alignment, dedicated deblur models, and live preview inference are future work and must not be labelled active until implemented and tested.
