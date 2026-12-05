# Android release verification

The release candidate used for the following usability checks was 33,407,642 bytes, SHA-256 `e4f11c6929ed1908ee86b25707157f4d9531f0a9158fbd07721d92e343b4ae6e`. The final signed APK was updated on the Seeker and the QA emulator on December 6 in Korea. [Final display and deadline regression checks](ai-ui-regression.md)

| Check | Environment | Result |
|---|---|---|
| Reproducible build | JDK 17.0.20.1, Gradle 8.13, SDK 36 | Release Kotlin, Java, resources, DEX, native packaging and offline assembleRelease passed. Full Android lint reported 0 errors and 38 warnings. |
| Signature and identity | Android Build Tools 36.0.0, `apksigner verify --verbose --print-certs` | APK Signature Scheme v2 verified. One signer. Certificate SHA-256 `469feec46312251011931951567cc863f874df9ab2b2747db1f0f7c7b627bdf2`. |
| Manifest inspection | `aapt dump badging` | dev.ghostwallet, version 0.1.0 (1), min SDK 28, target SDK 35, launcher dev.ghostwallet.MainActivity. Supported inference ABIs are arm64-v8a and x86_64. |
| APK contents | ZIP inspection against source | Both native model libraries match the final source binaries byte for byte. All four JSON assets match their source. The Android resources include 38 generated WebP illustrations. No filenames for a keystore, GGUF or .env file were present. |
| Android accounting and consent tests | Gradle-compiled release test classes, JUnitCore 4.13.2 | 7 of 7 passed. Coverage includes the common ledger and threshold vectors, exact quote expiry, missing quote with a later recross, malformed inputs, canonical serialization and recomputing a match from its original quantities and period. |
| Install over the earlier candidate | Isolated x86_64 Android 16 / API 36 emulator, 720 × 1440 at density 320 | adb install -r succeeded and the normal home screen launched. |
| Korean and enlarged text | Same 360dp emulator. Settings → 한국어, system font scale 2.0 | Opened Create a ghost → practice assets → editor. Home CTAs stayed legible. The My ghosts tab wraps to two lines at this text scale. |
| Rotation and process restart | Korean editor at font scale 2.0, 1440 × 720 landscape | The editor remained accessible after rotation. The language preference survived force-stop and relaunch. Original font and rotation settings were restored. |
| Saved rematch | Bundled recorded market capture, default-size English UI | Changed the original opening buy to a 7% entry, held B at 5%, started a private replay, force-stopped, reopened My ghosts and found the saved 7% / 5% match. |
| Notification permission denial | Settings → Enable notifications → Android permission dialog → Don't allow | Declining the request returned to the in-app match updates list. Force-stop and launch returned to a functional home screen. |
| Cold and warm incoming link | Explicit Android VIEW intent to MainActivity with `https://ghost-wallet.invalid/share/recorded` | Both a stopped process and an already running home screen opened the recorded match. Public HTTPS domain-association verification awaits an owned deployment. |

On this Windows machine Gradle's forked test worker failed to read its generated classpath under a non-ASCII cache path. The compiled seven tests were run directly with JUnitCore and the Gradle test runtime classpath. Full lint also ran and passed after the Android 9 snapshot conversion was corrected. Its remaining warnings cover dependency versions, optional Android features, Compose/KT idioms and model storage estimation.

The 360dp and rotation checks used an emulator. Separate evidence identifies the physical Seeker model tests and the wallet test environment.

## Additional checks on December 6 KST

On the same Android 16 emulator, the unmodified release opened the Android Sharesheet for the last recorded observation. Selecting a temporary, local, permission-free QA receiver produced the [actual exported PNG](../media/result-card.png). A private test receiver read the one explicitly granted content URI. No external service received the file.

- The PNG is 1080 × 1200 pixels and 164,635 bytes. Its SHA-256 is `82236b6aacf5ff43facfb2d1a5c0731c23ea2b308d41e27bf232a12513fc5300`. Visual inspection found the result `+0.038579 USDC` and timestamp `2026-12-05T14:33:53.245Z`, matching the last ledger valuation of +38,579 micro-USDC.
- The card contains the product art, simulated-match label and CoinGecko attribution. The image has IHDR, sBIT, sRGB, IDAT and IEND chunks. There are no EXIF or text chunks. Neither the visible card nor the share caption contains a wallet address, wallet balance, credential, private note or device identifier. The share extras consisted of the PNG stream and the CoinGecko attribution text. ClipData carried one item.
- The installed Google TalkBack service bound successfully. The test harness preserved active accessibility services while observing Android's accessibility focus. On the home screen, Create a ghost received accessibility focus. Hardware Tab traversed Settings → Create a ghost → Explore a recorded match, with matching keyboard and accessibility focus. No audible speech transcription or testing by blind users was performed.
- At system font scale 2.0, the installed TalkBack service remained bound on the comparison page. Ghost A, Ghost B, −7% and −5% each accepted accessibility focus. Tab moved keyboard and accessibility focus to Back and Settings. Both thresholds and the 20 USDC order remained visible. The English app title wrapped across four short lines in the comparison header. The emulator's original accessibility-service and font settings were restored.
- With text still at 200%, a 17 USDC comparison showed the supported live sizes and the Edit order size action. The connection button's Android accessibility node reported disabled. Repeating with 20 USDC changed that same node to enabled. These checks used the real release UI and its accessibility hierarchy.

The candidate exposed a raw HTTP 409 message after a missed submission deadline and read the wrong nested field for its available-cash summary. Both were corrected in the delivered APK. The final Seeker UI displayed a queued HOLD and 400 available USDC in a signed live match.
