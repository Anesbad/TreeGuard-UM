"""Evaluate local labelled photos. No uploads, no image names in results."""
import sys
from pathlib import Path
import numpy as np
import onnxruntime as ort
from PIL import Image, ImageOps

assets = Path("app/src/debug/assets/m3")
labels = ["leaning_tree", "broken_branch", "fallen_tree", "blocked_road", "other"]
root = Path(sys.argv[1])
groups = {k: [] for k in labels}
for line in (assets / "prompts.tsv").read_text().splitlines():
    key, *values = line.split()
    groups[key].append(np.array(values, dtype=float))
session = ort.InferenceSession(str(assets / "vision_model_quantized.onnx"))
matrix = np.zeros((5, 5), dtype=int)
accepted = correct = 0
for i, label in enumerate(labels):
    for path in (root / label).iterdir():
        if path.suffix.lower() not in (".jpg", ".jpeg", ".png"):
            continue
        with Image.open(path) as src:
            crop = ImageOps.fit(ImageOps.exif_transpose(src).convert("RGB"), (224, 224),
                                method=Image.Resampling.BILINEAR)
        x = np.asarray(crop) / 255 - [.48145466, .4578275, .40821073]
        x /= [.26862954, .26130258, .27577711]
        v = session.run(None, {"pixel_values": x.transpose(2, 0, 1)[None].astype("f")})[0][0]
        v /= np.linalg.norm(v)
        scores = np.array([max(np.dot(t, v) for t in groups[k]) for k in labels])
        pred = scores.argmax()
        matrix[i, pred] += 1
        if 1 / np.exp(100 * (scores - scores.max())).sum() >= .70:
            accepted += 1
            correct += int(pred == i)
if not matrix.sum():
    raise SystemExit("No photos found")
print("Rows actual, columns predicted", labels)
print(matrix)
print("Top-1 accuracy", matrix.trace() / matrix.sum())
print("Suggestion coverage", accepted / matrix.sum())
print("Suggestion accuracy", correct / accepted if accepted else "N/A")
for i, key in enumerate(labels):
    print(key, "recall", matrix[i,i] / matrix[i].sum() if matrix[i].sum() else "N/A")
