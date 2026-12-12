# Ghost Wallet 0.3.0 · December 12, 2026

The release APK is 38,126,683 bytes. [SHA-256](../releases/GhostWallet-0.3.0-release.apk.sha256) matches the signed artifact. The APK verifier found a v2 signature and the same certificate as 0.2.0. Certificate SHA-256 is `469feec46312251011931951567cc863f874df9ab2b2747db1f0f7c7b627bdf2`.

## Checks on this build

- Android build and signing completed. The Android unit suite passed all 31 cases. Lint reported 0 errors and 32 warnings.
- Seven new decision tests cover price boundaries, the two observed results, and missing quote handling. Three scorecard tests cover filtering and grouping of saved receipts.
- The English screens were rendered with Android Studio layoutlib. [Review](../media/preview-Review.png) · [Replay](../media/preview-Replay.png). The preview uses a saved record. The new APK still needs an end-to-end run on a connected device.
- The optional league server is unchanged. In the local run 18 tests passed and four needed socket permissions unavailable here. Private matches work without that service.

A second run used Node 24.22.3 and an [in-memory transport](server-in-process.mjs). All 22 original tests passed, including enrollment and recovery, a concurrent upstream outage, the provider MIME type and per-client snapshot limits. The fixture calls the actual request listeners with a request stream and a response collector. It never binds a port. TCP, TLS and external routing still require a separate check. The fixture runs only in the test process.

```sh
cd server
node --import ../evidence/server-in-process.mjs --test test/server.test.ts test/deploy.test.ts
```

## Reproduce the check

Follow [Android setup](../android/README.md), then run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` in android. Use an isolated test installation for a locally signed build. To check the release, install the published APK, choose a private match, approve the message in an MWA-compatible wallet, wait for the second price, and compare the decision against both observations. Change the dip and revisit the original result. Only a new signature should add a new match.

## Footage

The [verified 0.2 match](pocket-domain.md) used the official test wallet on an Android emulator. The [other 0.2 match](fresh-android-first-match.json) powers the interactive page. The Seeker clip shows on-device inference in 0.1. Voice and music were produced with Envato AI and are included in the edited film. The app illustration was generated for this project.
