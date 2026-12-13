# Offline AI model assets

This directory is reserved for the quantized on-device image-enhancement model.

No model is bundled in milestone 0.1. The camera currently provides native autofocus,
auto exposure, high-quality JPEG capture, and offline camera controls only.

Before enabling an AI label in the UI, a real model must be added and validated for:
- Input/output tensor shapes and data types.
- License and redistribution rights.
- CPU execution on ARM64.
- Peak memory and latency on the Helio G88 target.
- Natural-detail preservation (avoid hallucinated texture and plastic-looking faces).

The model must be loaded from app assets. No network download or server inference is permitted.
