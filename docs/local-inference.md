# Local inference on Android

## Install and try it

Open **Settings → Download model** on Wi-Fi, or copy the GGUF in the separate offline pack to Downloads and choose **Import model file**. Allow room for 396,705,472 bytes plus 16 MiB for a download. An import from Downloads keeps both the original and private copy until the original is removed. The private destination is `Context.getNoBackupFilesDir()/models/Qwen3-0.6B-Q4_K_M.gguf`. Android removes this file when the app is uninstalled.

Choose **Create a ghost → Use practice assets**. With airplane mode enabled, enter “If SOL falls 6.25% from the opening price, buy 17 USDC” and choose **Interpret on device**. The review fields should read 6.25% and 17 USDC. A Korean example is “SOL이 시작가에서 7.25% 빠지면 18 USDC만큼 매수해줘”. Network access is needed again for an online enrollment.

Downloads use a private partial file, HTTPS byte ranges, the immutable publisher revision and a final SHA-256 check. Cancel leaves the download available to resume. If the server starts over with HTTP 200, the app truncates the partial file. A corrupt full-length download is discarded. SAF imports use a separate temporary file. Publication uses an atomic rename after validation. Each fresh process checks the model checksum on its first inference.

## Model and runtime

| Component | Pinned input |
| --- | --- |
| Weights | Unsloth Qwen3-0.6B-Q4_K_M.gguf at `50968a4468ef4233ed78cd7c3de230dd1d61a56b` |
| Bytes and SHA-256 | 396,705,472 · `ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a` |
| Source model | Qwen/Qwen3-0.6B, Apache-2.0 |
| Runtime | llama.cpp b6500, commit `a7a98e0fffed794396b3fbad4dcdbbc184963645`, MIT |
| Build | Android NDK 28.2.13676358, CMake 3.22.1, C++17, CPU only. JNI builds for arm64-v8a and x86_64, with 16 KiB ELF alignment |
| Inference | Single model and context in the process, four threads, 1,024 context tokens, 128-token micro batches, greedy GBNF-constrained decoding |

The Qwen publisher revision for its official GGUF repository contains Q8_0. The separate Unsloth Q4_K_M release supplies the 4-bit weights chosen for this app. Both the publisher metadata and the bytes copied into the offline pack were checked. The GGUF embeds the Qwen tokenizer and chat template. The Java adapter renders the two-message ChatML sequence and the template’s empty thinking block for `enable_thinking=false`. Every decision resets the KV cache. JNI takes UTF-8 byte arrays so Korean text crosses the language boundary without modified-UTF-8 conversions. [Quantized file](https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/blob/50968a4468ef4233ed78cd7c3de230dd1d61a56b/Qwen3-0.6B-Q4_K_M.gguf) · [Qwen model card](https://huggingface.co/Qwen/Qwen3-0.6B) · [llama.cpp source](https://github.com/ggml-org/llama.cpp/tree/a7a98e0fffed794396b3fbad4dcdbbc184963645)

## What can become a draft

The engine produces a constrained record. For a reviewable buy it must copy the positive decline percentage and the USDC amount exactly. An independent check accepts only a full sentence expressing one SOL purchase from the match opening price. The supported precision is 0.01 percentage points and 0.000001 USDC, with a 400 USDC per-order limit. The strategy always goes through the visible editor and comparison. Negation, additional levels, an unrecognized unit, a contradictory direction, spending limits expressed in other units, and many valid paraphrases go to manual review. An incomplete sentence can produce a single missing-reference or missing-amount question. The result includes the raw model record and distinguishes questions selected by the model from questions selected by field validation. The editor supplies the second threshold for the A/B comparison.

The separate GhostModel.decide API receives the SOL mint, opening and current marks, spendable SOL and USDC, observation timestamp and a trusted decision cutoff. Its grammar allows BUY (20 USDC), SELL (0.1 SOL) and HOLD. Each reason must agree with the observed mark or describe a deliberate HOLD. Invalid input, a stale mark, model error, exhausted balance or a false explanation results in a recorded HOLD. The receipt contains a hash of the input, that input, the decision, units, model identity and the decision origin. A receipt must still pass the match engine’s cutoff and valid-quote checks before any simulated fill.

## Rebuild and reproduce

From the Android project directory, rebuild JNI libraries with the Android SDK installed locally.

```powershell
./model/build-native.ps1 -Sdk $env:ANDROID_HOME -Work ./model-build
./model/evaluation/build-harness.ps1 -Sdk $env:ANDROID_HOME -Jdk $env:JAVA_HOME -Work ./eval-build
```

The native build script downloads the pinned archive and verifies its SHA-256. The prebuilt libraries shipped in the source package allow a normal APK build without recompiling llama.cpp. To reproduce the isolated device test, use a connected ARM64 test phone and a fresh directory under `/data/local/tmp`. Set `$weights` to the path of the verified GGUF. The test harness invokes the same Java validator, checksum, prompt and JNI routines as the app. Its Context redirects only its private model directory. It does not simulate wallet approval or Compose interactions.

```powershell
adb -d shell mkdir -p /data/local/tmp/ghost_eval/models
adb -d push $weights /data/local/tmp/ghost_eval/models/Qwen3-0.6B-Q4_K_M.gguf
adb -d push ./eval-build/eval.jar /data/local/tmp/ghost_eval/eval.jar
adb -d push ./model/evaluation/cases.tsv /data/local/tmp/ghost_eval/cases.tsv
adb -d push ./model/src/main/jniLibs/arm64-v8a/libghost_model.so /data/local/tmp/ghost_eval/libghost_model.so
adb -d shell chmod 444 /data/local/tmp/ghost_eval/eval.jar
adb -d shell 'CLASSPATH=/data/local/tmp/ghost_eval/eval.jar app_process -Djava.library.path=/data/local/tmp/ghost_eval /system/bin dev.ghostwallet.ai.DeviceEvaluation /data/local/tmp/ghost_eval 0'
```

To check airplane mode, turn it on in Android and use the same command with `0 en03,ko04` at the end. Restore the previous radio setting when done. For 15 minutes of repeated inference, change the last argument from `0` to `900`. Append a comma-separated list of case IDs to restrict a run. The Devnet enrollment and wallet tests use a separate path.

The installer harness uses the same disposable test directory. On Wi-Fi, append `range` to resume the last 256 KiB against the real distribution server. The earlier transfer is simulated by truncating a verified copy at the resume offset.

```powershell
adb -d shell 'CLASSPATH=/data/local/tmp/ghost_eval/eval.jar app_process -Djava.library.path=/data/local/tmp/ghost_eval /system/bin dev.ghostwallet.ai.InstallEvaluation /data/local/tmp/ghost_eval range'
```

## Device observations

On a physical Solana Seeker running Android 16, a clean download over Wi-Fi stopped after 1,470,724 bytes. The same installation resumed against the pinned Hugging Face URL and finished checksum verification after 58.851 seconds total. Importing the complete file already on the phone took 0.674 seconds in a separate trial. Truncated and full-size corrupted files were rejected, and a cancelled import left the installation available to retry. These times cover the model transfer and verification. [Installer results](../evidence/ai/model-install.json)

With airplane mode enabled, the released ARM64 engine read an English 5.01% / 19.25 USDC hypothesis and a Korean 0.25% / 400 USDC hypothesis. Both model records reproduced the original numbers and returned reviewable drafts. Measured times were 7.450 and 6.313 seconds with another inference workload active on the device. The previous network state was restored after the check. [Offline observations](../evidence/ai/offline-device.json)

The 36 fixed inputs contain 18 English and 18 Korean examples. The acceptance gate is also exercised with deliberately incorrect model output, independent of model accuracy. From the Android directory, after building the evaluation harness, run the host guard test.

```powershell
& "$env:JAVA_HOME/bin/java.exe" -cp ./eval-build/classes dev.ghostwallet.ai.RuleGuardTest
```

The host guard suite passed all 15 cases. A synthetic storage-capacity test rejected a download one byte below its required free space and accepted exact-capacity full and resumed downloads. Physical storage-exhaustion testing remains open. A separate check compared the app's English and Korean UTF-8 prompt bytes with the output of the GGUF's own Jinja chat template. Both matched. [GGUF and template verification](../evidence/ai/gguf-metadata.json)

| First-pass metric on the physical Seeker | Observed |
| --- | --- |
| Output matches the grammar | 36 / 36 |
| Raw model record exactly matches expected semantics | 12 / 36 |
| Final draft, question or manual routing matches the annotated expectation | 34 / 36 |
| Valid threshold-buy sentences yielding the correct reviewable draft | 10 / 12 |
| Correct single-field clarification questions | 4 / 4 from field validation; 0 / 4 from the raw model |
| Incorrect amount, action or condition accepted as a reviewable draft | 0 / 36 |
| Cold first call including checksum, model load and generation | 4.023 s |
| Warm latency, median / p95 | 3.329 s / 3.830 s |
| Highest process resident set during the first 36 | 699,440 KiB |

Two valid Korean sentences went to manual editing. For ko02 the model copied 4% / 12 USDC in place of 10% / 12.50 USDC. For ko03 it reduced 5.01% to 5%. The independent validator blocked both drafts. These observations support the limited, review-first experience and document the scope of the fixed test set. [Inputs](../android/model/evaluation/cases.tsv) · [Expected and observed records](../evidence/ai/evaluation.json)

The Seeker then completed a 903-second endurance window with 257 strategy interpretations and one model load. Median latency was 3.360 seconds and p95 was 4.079 seconds. The first and last groups of 36 inputs had medians of 3.330 and 3.352 seconds. The process reached 707,780 KiB peak RSS. Android reported battery temperatures of 34.0°C at the start, 39.0°C near the midpoint and 42.0°C at the end. The phone was connected by USB and shared with foreground app, wallet and recording QA. These temperatures describe its battery sensor. [Per-call endurance measurements](../evidence/ai/endurance.json)

In three separate fixed portfolio rounds, the on-device competitor selected HOLD each time. The recorded reasons identified a lower mark, a higher mark, and a deliberate wait with no available assets. A stale timestamp independently returned a guard-origin HOLD in the main evaluation. A separate on-device inference was cancelled in progress and the original sentence was successfully submitted again. [Model decisions](../evidence/ai/model-decisions.json) · [Cancellation and installation evidence](../evidence/ai/model-install.json) · [Release APK linkage](../evidence/ai/apk-linkage.json)
