# M3 validation record

Model `clip-b32-int8-prompts-v1` uses the original 0.70 threshold. The model and threshold were unchanged throughout this evaluation.

## Public-photo pilot

The [per-image records](M3-results.csv) include Commons source links, reference categories, scores, predictions and image hashes. We used 15 distinct Wikimedia Commons thumbnails requested at 330 px width, three per category. Reference categories were assigned from the original file titles before inference. A tree blocking a road takes precedence over a fallen tree. The other group contains two park benches and parkland. File titles provide weak labels. No independent human review or UM field study is claimed.

The desktop ONNX run matched 10 of 15 reference labels (66.7%). Four predictions reached the suggestion threshold and all four matched. Three of these were blocked roads. Eleven required manual selection, including all five mismatches. The UI can still display an uncertain label. Four suggestions are too few to estimate reliability.

| Reference / predicted | Leaning | Branch | Fallen | Blocked | Other |
|---|---:|---:|---:|---:|---:|
| Leaning | 1 | 0 | 1 | 0 | 1 |
| Branch | 0 | 0 | 1 | 2 | 0 |
| Fallen | 0 | 0 | 3 | 0 | 0 |
| Blocked | 0 | 0 | 0 | 3 | 0 |
| Other | 0 | 0 | 0 | 0 | 3 |

Broken branches were never the top prediction. The earlier Android demo image also showed a broken limb in a parking area and received a blocked-road suggestion at 85.9%. That separate example was excluded from the public sample. Keep manual review enabled. Before deployment, test more branch and leaning examples on held-out UM photos, including branches beside parked cars. Desktop preprocessing differs from the Android JPEG path.

To reproduce locally, run `python tools/m3/evaluate.py build/m3/public` with the dependencies in [M3 setup](M3.md). The build directory is disposable. For another checkout, retrieve each source thumbnail at the same width, verify its SHA-256 and put it under its expected category. No third-party photos are included in the report.

## Integration evidence

Codex ran 31 JVM tests, 15 backend tests and two Android instrumentation tests during development. Debug build succeeded. Lint reported 56 warnings and zero errors. The instrumentation input was synthetic.

The gallery flow accepted a suggestion, allowed correction and reset the choice on replacement. The separate emulator camera test disabled Wi-Fi and mobile data while leaving the local ADB tunnel configured. The model scored fallen tree at 57.3%. Manual selection of Other produced a pending report. After reconnect the fixture returned HTTP 201 for `20edcb83-f1fd-467a-90fe-e27b33d6270b`. Room retained fallen_tree, low_confidence and the final other category. The M6 admin API returned other for the same UUID. This tests local integration only.

## Follow-up comparison on 19 additional photos

The first 15 images became development examples after prompt testing. An expanded prompt set matched 9/15, another matched 10/15, and a narrower candidate matched 11/15. We compared only the narrower candidate with v1 on the [second batch](M3-comparison.csv). The 19 new images use the same title-based method, with additional examples of leaning trees and branches. The road group includes a farm track. The other group contains benches, so neither group represents a full range of campus conditions.

To reproduce the candidate in a separate checkout, insert the following before tokenizer initialization in tools/m3/encode.py, regenerate the vectors and evaluate the same photos. The packaged vectors remain unchanged.

```python
prompts["leaning_tree"] += ["a leaning tree"]
prompts["broken_branch"] += ["a broken tree branch", "a tree with a broken branch",
                             "a fallen branch", "a broken bough on the ground"]
prompts["blocked_road"] = ["a fallen tree blocking a paved road"]
```

| Metric | Shipped v1 | Candidate |
|---|---:|---:|
| Top match agrees with title | 11/19 | 12/19 |
| Leaning | 3/5 | 3/5 |
| Broken branch | 2/5 | 3/5 |
| Fallen tree | 0/3 | 0/3 |
| Blocked road | 3/3 | 3/3 |
| Other | 3/3 | 3/3 |
| Suggestions enabled at 0.70 | 3/19 | 2/19 |
| Suggestions matching title | 2/3 | 1/2 |

Keep v1. The extra correct branch prediction scored 0.420 and still needed manual selection. One correct road suggestion dropped below threshold. Both variants gave a high road score to [a tree extending into a road](https://commons.wikimedia.org/?curid=122227052). The title describes a fallen tree and the image also shows a partial obstruction. We kept the original label to avoid changing the benchmark after inspection. The two remaining fallen trees are in open fields. Test these cases with locally agreed labels before changing the threshold. These counts describe the sample only.
