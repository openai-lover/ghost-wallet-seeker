# AI detail regression, corrected candidate

December 6, 2026 KST. The [signed release APK](../releases/GhostWallet-0.1.0-release.apk) is version 0.1.0 (1), 33,424,026 bytes, SHA-256 `c6ba2920b28df8a6ccb2f6db1cb913c22a8385edac824dd31ac718567902e76e`. Build Tools 36 verified the existing v2 signature. Release compilation and full Android lint passed with zero errors and 39 warnings. All nine Gradle-compiled JUnit tests passed through JUnitCore.

The dedicated Android 16 / API 36 x86_64 emulator accepted `adb install -r` over the previous release. A locally signed instrumentation package attached to the unmodified candidate and rendered its production LiveAi composable. The local loopback fixture provided missing and present remote state, plus controlled server round IDs and a stale observation. The native guard selected HOLD for the intentionally stale input. This test exercises UI and submission behavior, not model accuracy or real-world fill performance.

| Input | Observed result |
|---|---|
| No remote AI basket | Available USDC · Unavailable |
| `state.ai.basket.cash=380250001`, incorrect alternative `state.ai.cash=990000000` | Available USDC · 380.250001 |
| First submission for round 100 returns HTTP 409 `late_or_stale_context` | “This round closed. The ghost will decide again at the next fresh round.” |
| Second poll repeats round 100, third poll offers 101 | Actual HTTP POST sequence [100, 101]. The UI showed queued · HOLD for 101 without another tap. |

The instrumentation created no enrollment or fill and removed its temporary per-test preference entries. The production server and physical Seeker were not used in this test.
