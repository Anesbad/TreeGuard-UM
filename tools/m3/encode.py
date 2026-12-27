"""Run from repo root after downloading the pinned CLIP files (docs/M3.md)."""
from pathlib import Path
import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer

cache = Path("build/m3")
assets = Path("app/src/debug/assets/m3")
prompts = {
    "leaning_tree": ["a standing tree with its trunk leaning dangerously sideways",
                     "a tilted tree about to fall over"],
    "broken_branch": ["a snapped tree limb hanging from a tree",
                      "a broken branch with leaves on the ground"],
    "fallen_tree": ["a whole uprooted tree lying on the grass",
                    "a fallen tree trunk lying on its side"],
    "blocked_road": ["a fallen tree blocking a paved road",
                     "tree branches obstructing traffic on a street"],
    "other": ["a healthy upright tree", "a clear open road without obstructions",
              "an ordinary campus scene without tree damage", "an unrelated object indoors"],
}
tokenizer = Tokenizer.from_file(str(cache / "tokenizer.json"))
model = ort.InferenceSession(str(cache / "text_model_quantized.onnx"))
with (assets / "prompts.tsv").open("w", encoding="ascii", newline="\n") as out:
    for key, descriptions in prompts.items():
        for description in descriptions:
            ids = np.array([tokenizer.encode("a photo of " + description).ids], dtype=np.int64)
            inputs = {"input_ids": ids, "attention_mask": np.ones_like(ids)}
            v = model.run(["text_embeds"], {i.name: inputs[i.name] for i in model.get_inputs()})[0][0]
            assert v.shape == (512,)
            print(key, *(f"{x:.8g}" for x in v / np.linalg.norm(v)), sep="\t", file=out)
