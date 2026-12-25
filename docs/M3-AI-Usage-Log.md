# M3 AI Usage Log — draft for student review

Tool used: OpenAI Codex. Scope: M3 Photo Categorisation. The following are selected exact user prompts from this session.

> Analyse this entire repository. I am responsible for M3 Photo Categorisation.
>
> Check the current Git branch, existing M1 and M2 implementations, and explain how I should implement and integrate M3.
>
> Do not modify any files yet.

Codex inspected local Git references, Android code, backend validation and module documentation. It proposed preserving the user's category separately from AI metadata.

> 那帮我实现吧

Codex generated substantial Android implementation code, UI changes, model integration, prompts, evaluation scripts, tests and documentation. It selected pretrained CLIP with ONNX Runtime and a provisional 0.70 threshold. It also made MapLibre build compatibility changes. The model weights were downloaded, not trained by the student.

> 开始测试功能，这是run的程序
>
> 帮我测试
>
> 你不能完成吗？

Codex operated Android emulators, ran automated checks and compared the local report with the M6 fixture API. It selected and scored public thumbnails using title-derived labels. See [results and limitations](M3-validation.md). Generated tests and interpretations are assistant work.

## Student record to complete before submission

Independent student verification, subsequent edits and original design decisions are unconfirmed. Record the actual files reviewed, reasoning, changes, tests personally repeated and observed results. Include further relevant prompts from the full conversation and follow the course disclosure requirements. Do not claim assistant-executed tests as personal verification.

> 进行下一步操作，你能自行完成就自行完成，不能就指示我

Codex tried three prompt variants on the original pilot, compared the selected variant against v1 on 19 additional public thumbnails, reviewed the three fallen-tree images and retained v1. See M3-comparison.csv and M3-validation.md for the decision and unresolved errors.
