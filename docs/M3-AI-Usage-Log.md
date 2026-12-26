# M3 AI Usage Log — draft for student review

Tool used: OpenAI Codex. Scope: M3 Photo Categorisation. The first prompt is quoted in English as entered. The remaining prompts are English translations of Chinese messages. The original wording is available in the session transcript.

> Analyse this entire repository. I am responsible for M3 Photo Categorisation.
>
> Check the current Git branch, existing M1 and M2 implementations, and explain how I should implement and integrate M3.
>
> Do not modify any files yet.

Codex inspected local Git references, Android code, backend validation and module documentation. It proposed preserving the user's category separately from AI metadata.

> Please implement it for me.

Codex generated substantial Android implementation code, UI changes, model integration, prompts, evaluation scripts, tests and documentation. It selected pretrained CLIP with ONNX Runtime and a provisional 0.70 threshold. It also made MapLibre build compatibility changes. The model weights were downloaded, not trained by the student.

> Start testing the features. Here is the running app.
>
> Please test it for me.
>
> Can't you finish it?

Codex operated Android emulators, ran automated checks and compared the local report with the M6 fixture API. It selected and scored public thumbnails using title-derived labels. See [results and limitations](M3-validation.md). Generated tests and interpretations are assistant work.

> Proceed with the next step. Complete what you can independently and guide me through anything you cannot do.

Codex tried three prompt variants on the original pilot, compared the selected variant against v1 on 19 additional public thumbnails, reviewed the three fallen-tree images and retained v1. See M3-comparison.csv and M3-validation.md for the decision and unresolved errors.

## Student record to complete before submission

Independent student verification, subsequent edits and original design decisions are unconfirmed. Record the actual files reviewed, reasoning, changes, tests personally repeated and observed results. Include further relevant prompts from the full conversation and follow the course disclosure requirements. Do not claim assistant-executed tests as personal verification.
