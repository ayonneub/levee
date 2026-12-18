"""
Export HAUNet3+ (UNet_3Plus_DeepSup_AC) to ExecuTorch with the XNNPACK backend.

Put these 3 files in the same folder (e.g. upload them to Google Colab):
    export_haunet_xnnpack.py
    HAUNET_3Plus.py
    HAUNet3+_a0.67_dsexp.pth

Then run:
    pip install executorch==0.7.0          # must match app: org.pytorch:executorch-android:0.7.0
    python export_haunet_xnnpack.py --weights "HAUNet3+_a0.67_dsexp.pth"
    # optional, smaller + faster:
    python export_haunet_xnnpack.py --weights "HAUNet3+_a0.67_dsexp.pth" --mode int8 --calib-dir calib_images

Outputs:
    fp32 -> haunet3plus_320_fp32_xnnpack.pte
    int8 -> haunet3plus_320_int8_xnnpack.pte
Copy the result to app/src/main/assets/ (and set the file name in Models.kt for int8).
"""
import argparse
import glob
import os

import torch
from executorch.backends.xnnpack.partition.xnnpack_partitioner import XnnpackPartitioner
from executorch.exir import to_edge_transform_and_lower

from HAUNET_3Plus import UNet_3Plus_DeepSup_AC

INPUT_SIZE = 320


def load_state_dict(weights_path: str) -> dict:
    ckpt = torch.load(weights_path, map_location="cpu", weights_only=False)
    if isinstance(ckpt, torch.nn.Module):
        return ckpt.state_dict()
    if isinstance(ckpt, dict):
        for key in ("state_dict", "model_state_dict", "model", "net"):
            if key in ckpt and isinstance(ckpt[key], dict):
                ckpt = ckpt[key]
                break
    # Strip DataParallel / torch.compile prefixes.
    return {k.removeprefix("module.").removeprefix("_orig_mod."): v for k, v in ckpt.items()}


def build_model(weights_path: str) -> torch.nn.Module:
    state = load_state_dict(weights_path)

    # With dropout_p > 0 a Dropout2d is inserted at index 3 of every encoder block, so the
    # second conv moves from block.3 to block.4. Detect that so the weights load cleanly.
    # (Dropout does nothing in eval mode, so the exact p value does not matter.)
    w = state.get("conv1.block.4.weight")
    dropout_p = 0.1 if (w is not None and w.dim() == 4) else 0.0
    n_classes = state["outconv1.weight"].shape[0]
    print(f"Detected: dropout={'yes' if dropout_p else 'no'}, n_classes={n_classes}")

    model = UNet_3Plus_DeepSup_AC(in_channels=3, n_classes=n_classes, is_batchnorm=True,
                                  dropout_p=dropout_p, att_ratio=16)
    model.load_state_dict(state, strict=True)
    return model.eval()


class InferenceWrapper(torch.nn.Module):
    """Returns ONLY the main output d1. The model already applies sigmoid -> no extra sigmoid."""

    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, x):
        return self.model(x)[0]


def load_calibration(calib_dir: str, n: int = 32):
    # Use real levee photos, preprocessed EXACTLY like the app (resize 320, /255).
    from PIL import Image
    import numpy as np
    files = sorted(glob.glob(os.path.join(calib_dir, "*.*")))[:n]
    for f in files:
        img = Image.open(f).convert("RGB").resize((INPUT_SIZE, INPUT_SIZE), Image.BILINEAR)
        arr = torch.from_numpy(np.asarray(img, dtype="float32") / 255.0).permute(2, 0, 1)
        yield arr.unsqueeze(0)


def quantize_int8(model, example, calib_dir):
    from executorch.backends.xnnpack.quantizer.xnnpack_quantizer import (
        XNNPACKQuantizer, get_symmetric_quantization_config)
    try:
        from torchao.quantization.pt2e.quantize_pt2e import prepare_pt2e, convert_pt2e
    except ImportError:  # older torch
        from torch.ao.quantization.quantize_pt2e import prepare_pt2e, convert_pt2e

    quantizer = XNNPACKQuantizer()
    quantizer.set_global(get_symmetric_quantization_config(is_per_channel=True))

    m = torch.export.export(model, example).module()
    m = prepare_pt2e(m, quantizer)
    count = 0
    with torch.no_grad():
        for x in load_calibration(calib_dir):
            m(x)
            count += 1
    if count == 0:
        raise SystemExit(f"No calibration images found in {calib_dir}")
    print(f"Calibrated on {count} images")
    return convert_pt2e(m)


def verify(pte_path: str, reference: torch.nn.Module, example):
    """Runs the .pte with the ExecuTorch Python runtime and compares to PyTorch."""
    try:
        from executorch.runtime import Runtime
    except ImportError:
        print("(skipping verification: executorch.runtime not available)")
        return
    method = Runtime.get().load_program(pte_path).load_method("forward")
    got = method.execute([example[0]])[0]
    with torch.no_grad():
        want = reference(example[0])
    diff = (got - want).abs().max().item()
    agree = ((got > 0.5) == (want > 0.5)).float().mean().item() * 100
    print(f"Verify: output {tuple(got.shape)}, range [{got.min():.3f}, {got.max():.3f}], "
          f"max diff vs PyTorch {diff:.5f}, mask agreement {agree:.2f}%")


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--weights", required=True)
    p.add_argument("--mode", choices=["fp32", "int8"], default="fp32")
    p.add_argument("--calib-dir", default="calib_images")
    args = p.parse_args()

    reference = InferenceWrapper(build_model(args.weights)).eval()
    example = (torch.rand(1, 3, INPUT_SIZE, INPUT_SIZE),)

    model = quantize_int8(reference, example, args.calib_dir) if args.mode == "int8" else reference

    exported = torch.export.export(model, example)
    program = to_edge_transform_and_lower(
        exported, partitioner=[XnnpackPartitioner()]
    ).to_executorch()

    out_name = f"haunet3plus_{INPUT_SIZE}_{args.mode}_xnnpack.pte"
    with open(out_name, "wb") as f:
        f.write(program.buffer)

    # Sanity check: a real XNNPACK export contains the delegate name.
    delegated = b"XnnpackBackend" in program.buffer
    print(f"Saved {out_name}  ({len(program.buffer) / 1e6:.1f} MB)  XNNPACK delegated: {delegated}")
    if not delegated:
        raise SystemExit("ERROR: nothing was delegated to XNNPACK - the model would run very slowly.")

    verify(out_name, reference, example)


if __name__ == "__main__":
    main()
