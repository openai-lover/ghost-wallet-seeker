# Ghost Wallet for Android

## Build and install

Install JDK 17 and Android SDK Platform 36, Build Tools 35.0.0 and Platform Tools. Set `JAVA_HOME` and `ANDROID_HOME`. The Gradle wrapper is included. The supported device is 64-bit Android 9 or later. Both arm64-v8a and x86_64 include the inference runtime.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

To reproduce a signed release, supply your own PKCS#12 signing identity. Keep the keystore outside this repository. The example uses the key alias `ghost`. Subsequent installs over an existing package require the same signing key.

```sh
keytool -genkeypair -keystore ../ghost-private.p12 -storetype PKCS12 -alias ghost -keyalg RSA -keysize 3072 -validity 7300
export GHOST_SIGNING_STORE="$PWD/../ghost-private.p12"
read -rs GHOST_SIGNING_PASSWORD
export GHOST_SIGNING_PASSWORD
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

On Windows, use `gradlew.bat` and set the equivalent variables in PowerShell. The submitted source references the local inference library in `model/src/main/jniLibs`. Its native build recipe and model SHA-256 are in the model directory. No API keys are needed to open the recorded match.

## Official scaffold and versions

The template catalog was queried through the official Solana Mobile CLI. Project creation used the following command, with CLI package version 0.6.0.

```sh
npx solana-mobile@latest create --list-templates
npx solana-mobile@latest create ghost-template --template kotlin-compose-minimal --skip-git --skip-install --skip-init
```

The upstream path is [solana-mobile/templates/mobile/kotlin-compose-minimal](https://github.com/solana-mobile/templates/tree/2818bb5fe76bdac628b325e3b2c6c457d7d3449e/mobile/kotlin-compose-minimal). The generated version catalog's Git blob hash was checked against upstream and matched `4582226a6430664500ff6c95a2e2aa16542d5ecc`.

The generated template was configured for Gradle 9.7.1, Android Gradle Plugin 9.3.2, SDK 37 and Seeker Connect 0.2.0. This build adapts the scaffold to the installed SDK 36 and directly uses the official Kotlin MWA client for Devnet signing and memo submission. Runtime resolution is pinned in `app/gradle.lockfile`. The primary build versions are Gradle 8.13, Android Gradle Plugin 8.11.1, Kotlin 2.1.10, Compose BOM 2025.09.01 and Mobile Wallet Adapter 2.0.3.

## Judge path

1. Launch the app in English. Choose **Explore a recorded match**. The card gives the capture interval in UTC and opens the source pool. View the turning point and step through the original decisions.
2. Choose **Change one rule** and edit A's threshold. B's threshold and order size are locked in this mode. Start a private replay to save a new match on the phone. The local SQLite archive survives a restart.
3. For a signed live enrollment, start the server described in the top-level README, connect the test phone via USB, then run `adb reverse tcp:8787 tcp:8787`. Choose **Create a ghost**, **Use practice assets**, **Compare ghosts**, then **Judge · 10 minutes**. Connect a compatible wallet, review the challenge and approve the Devnet message. The server verifies the signature before the match is archived. Memo proof is a separate optional action and requires Devnet SOL.

The default judge endpoint is `http://127.0.0.1:8787`. A publicly deployed HTTPS service can be selected in Settings. Remote cleartext is blocked. A healthy private server and an MWA-compatible wallet on the same device are needed for live enrollment. Device reconnects may clear adb port forwarding. Set it again before the next online match.

For public Android App Links, build with `-PghostLinkHost=your-owned-host.example` and host the server under the same HTTPS origin. Configure the server's `ANDROID_CERT_SHA256` for the release signing certificate and `APK_URL` for your approved HTTPS download. Android routes verified `/share/recorded`, `/share/strategy/{hash}` and weekly `/share/match/{id}` links into the app. Other clients get a read-only browser preview. The local release declares the reserved `ghost-wallet.invalid` host because a public domain has not been provisioned.

## Local inference

In Settings, download or import the pinned 396,705,472-byte Qwen3-0.6B Q4_K_M GGUF. Installation verifies SHA-256 and can resume supported HTTP downloads. In the editor use a new English or Korean sentence with a starting reference, an exact percent and a USDC amount. Confirm the proposed direction, threshold and order size before progressing. The manual fields work offline. The on-device AI can also act one round at a time in the recorded market experiment. Personal and judge live matches accept on-device decisions while their detail screen is open, when the local judge service is running.

## Simulation and fairness

The native app never imports a private key. Practice fills use previously captured exact-size, same-round Jupiter quotes. A quote already includes its route costs. The modeled chain fee is zero. A missing or size-mismatched quote yields an unfilled order. A fixed common basket is required for weekly comparisons. Personal replays use the chosen practice amounts or a read-only public wallet snapshot. Per-match results store the snapshot, configured thresholds, strategy parent and capture period. Chain Memo proof and Ed25519 enrollment are separate from simulated positions.

Use **Settings → 한국어** to change the interface language. Market evidence keeps provider event identifiers, UTC timestamps, proof hashes and source-native reason codes intact.

## Android verification

Run `./gradlew :app:testReleaseUnitTest :app:lintRelease`. The tests exercise both server ledger vectors from the bundled `engine-golden.json`, a first crossing with no quote and a later recross, decimal bounds, direction of the drop, and canonical JSON for a signed challenge. On Windows with JDK 17, use an ASCII path for Gradle's cache if its generated worker argument file cannot load `GradleWorkerMain`. The tests can also run with JUnitCore using the project's compiled unit-test runtime classpath.
