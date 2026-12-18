# Levee Inspector

An Android app that detects **levee defects** in photos using deep-learning segmentation models that run **entirely on the device** — no internet connection or server needed.

Take a photo (or pick one from the gallery), choose a defect type, and the app highlights the affected area, reports how much of the image is flagged, and shows the inference time. A draggable before/after slider lets you compare the original photo with the detection overlay.

## Supported defects

| Defect | What it detects | Model | Runtime |
|---|---|---|---|
| Sinkhole | Ground collapse and depressions | HAUNet3+ (320×320) | ExecuTorch + XNNPACK |
| Sand Boil | Seepage boils near the levee toe | `sandboil_best_model.tflite` | TensorFlow Lite |
| Crack | Surface cracking | `crack_best_model_select_tf_ops.tflite` | TensorFlow Lite (Select TF ops) |
| Burrow | Animal burrow holes | `burrow_best_model_select_tf_ops.tflite` | TensorFlow Lite (Select TF ops) |
| Rutting | Vehicle ruts on crown/slope | `rutting_best_model_select_tf_ops.tflite` | TensorFlow Lite (Select TF ops) |
| Encroachment | Vegetation / structures | `encroachment_best_model_select_tf_ops.tflite` | TensorFlow Lite (Select TF ops) |

The result is rated by flagged area: **Nothing detected** (< 0.5 %), **Localized** (< 5 %), **Moderate** (< 15 %), **Extensive** (≥ 15 %).

## Tech stack

- Kotlin + Jetpack Compose (Material 3)
- TensorFlow Lite 2.16.1 (+ Select TF ops)
- PyTorch ExecuTorch 0.7.0 with the XNNPACK backend
- Min SDK 24 · Target SDK 36 · ABI: `arm64-v8a` only

## Project structure

```
app/src/main/
├── assets/                  # Model files bundled into the APK (.tflite, .pte)
└── java/com/example/levee/
    ├── MainActivity.kt      # Compose UI
    ├── Models.kt            # Model catalog (add/change models here)
    ├── Segmenter.kt         # Common interface, pre/post-processing, overlay rendering
    ├── SegmentationHelper.kt# TensorFlow Lite backend
    ├── ExecuTorchSegmenter.kt # ExecuTorch backend
    └── AssetUtils.kt
models/                      # Source models: PyTorch weights (.pth), architecture, exported files
tools/export_haunet_xnnpack.py  # Exports HAUNet3+ to an ExecuTorch .pte file
```

## Getting started

### Requirements

- Android Studio (recent version supporting AGP 9.x)
- An **arm64 Android phone** (most phones from the last several years). To use an x86_64 emulator, add `"x86_64"` to `abiFilters` in `app/build.gradle.kts`.
- [Git LFS](https://git-lfs.com/) — the model files are stored with Git LFS.

### Clone and run

```bash
git lfs install
git clone https://github.com/ayonneub/levee.git
```

Open the folder in Android Studio, let Gradle sync, connect your phone, and press **Run**.

> If the app reports that a model can't be loaded, the model files were probably not downloaded. Run `git lfs pull` inside the project folder.

## Re-exporting the sinkhole model (optional)

The sinkhole model is a PyTorch HAUNet3+ network converted to ExecuTorch. To regenerate it:

```bash
cd models
pip install executorch==0.7.0     # must match the app's executorch-android version
python ../tools/export_haunet_xnnpack.py --weights "HAUNet3+_a0.67_dsexp.pth"
# Optional, smaller & faster int8 version (needs a folder of calibration photos):
python ../tools/export_haunet_xnnpack.py --weights "HAUNet3+_a0.67_dsexp.pth" --mode int8 --calib-dir calib_images
```

Copy the resulting `.pte` file into `app/src/main/assets/` and update the file name in `Models.kt` if it changed.

## Adding a new model

1. Put the `.tflite` (or `.pte`) file in `app/src/main/assets/`.
2. Add a `ModelSpec(...)` entry to `ModelCatalog.all` in `Models.kt`.

Models are expected to take an RGB image scaled to 0–1 and output a single-channel mask (probabilities or logits; values above 0.5 are counted as the defect).
