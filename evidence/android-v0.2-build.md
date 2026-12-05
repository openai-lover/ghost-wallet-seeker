# Android 0.2.0 release checks

The signed 0.2.0 release has Android version code 2, package name `dev.ghostwallet`, and a size of 36,688,538 bytes. Its SHA-256 is `e45690e4883d544e819083f7de5860a6d8044d32f05a54984b378b060e5c1a5c`. The Android build-tools verifier accepted the v2 signature. The RSA release certificate SHA-256 is `469feec46312251011931951567cc863f874df9ab2b2747db1f0f7c7b627bdf2`.

| Check | Result |
|---|---|
| Assemble release | Passed with JDK 17 and SDK 36. The APK includes the private Ed25519 signature verifier, public service endpoints, local archive, Android widget and model JNI for ARM64 and x86-64. |
| Lint release | 0 errors, 44 warnings. |
| Android unit tests | 21 passed across `PracticeTest`, `PocketMatchTest`, `PocketWidgetTest` and `RuleEvidenceTest`. Gradle compiled the Kotlin and Java release test classes. The Windows Gradle worker failed to load its launcher class from a path containing Korean characters. JUnitCore 4.13.2 executed all four compiled classes on the release test runtime classpath. |
| Runtime defaults | The private first match asks the default Mainnet MWA wallet to sign an off-chain message. It uses public market origins and local storage. The optional server-ranked competition has a separate Devnet wallet session and a separately configurable endpoint. |
| Android App Links | Build identity is `ghost-wallet-seeker.vercel.app`. Verifying an external deployment and its Digital Asset Links response is a separate check. |

Mobile market-engine tests covered signed-rule tampering, stale or repeated observations, the 60-second closing gate, exact-size quotes, a crossed threshold with an unavailable fill, price disagreement and the direct CoinGecko price path. Widget tests covered a pending position, the correct leading ghost and an even finish. User acceptance on an installed phone is recorded separately from these build checks.
