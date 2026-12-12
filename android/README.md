# Ghost Wallet for Android

## Build and install

Install JDK 17 and Android SDK Platform 36, Build Tools 35.0.0 and Platform Tools. Set `JAVA_HOME` and `ANDROID_HOME`. The Gradle wrapper is included. The supported device is 64-bit Android 9 or later. Both arm64-v8a and x86_64 include the inference runtime.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

To reproduce a signed release, supply your own PKCS#12 signing identity. Keep the keystore outside this repository. The example uses the key alias `ghost`. Subsequent installs over an existing package require the same signing key.

```sh
keytool -genkeypair -keystore "$HOME/ghost-private.p12" -storetype PKCS12 -alias ghost -keyalg RSA -keysize 3072 -validity 7300
export GHOST_SIGNING_STORE="$HOME/ghost-private.p12"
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

The generated template was configured for Gradle 9.7.1, Android Gradle Plugin 9.3.2, SDK 37 and Seeker Connect 0.2.0. This build adapts the scaffold to the installed SDK 36 and uses the official Kotlin MWA client for Mainnet off-chain signatures and the optional Devnet league. Runtime resolution is pinned in `app/gradle.lockfile`. The primary build versions are Gradle 8.13, Android Gradle Plugin 8.11.1, Kotlin 2.1.10, Compose BOM 2025.09.01 and Mobile Wallet Adapter 2.0.3.

## Judge path

1. On a phone with an MWA-compatible Solana wallet, choose **Start a wallet match**. Read the two rules and press **Sign and start match**. The wallet authorizes the selected Mainnet account and signs a message in one session. The app verifies Ed25519 and saves the signed rules locally.
2. On an internet connection, read the opening price, Jupiter's 20 USDC quote and simulated fill. The app checks for another fresh price after 60 seconds. It preserves the price source selected at opening and displays the two simulated outcomes when it obtains the closing observation. A rate limit or stale feed can extend the wait. Reopen the pending match from **My ghosts** to resume.
3. Tap **Race again** and change B's dip threshold, or share the completed result. From Android's widget picker, **Ghost Wallet · My match** opens the most recently saved private match and shows its last result. The widget updates as the app records observations.

**Explore a recorded match** opens the included market recording offline. **Change one rule** starts a replay with A's new threshold and the original period. The SQLite archive keeps personal matches across restarts.

Server-verified competition entries are a separate feature. Configure a league service in Settings or build with `-PghostServiceUrl=https://your-league-host.example`. These entries use a Devnet message. The optional Devnet Memo can require fee funds. For development, the server also supports loopback and Android USB port forwarding as described in the service README.

For public Android App Links, build with `-PghostLinkHost=your-owned-host.example` and serve the release certificate's Digital Asset Links association under that host. Configure the server's `ANDROID_CERT_SHA256` and `APK_URL` if it serves this origin. Android routes verified `/share/recorded`, `/share/strategy/{hash}` and weekly `/share/match/{id}` links into the app. The link host and optional ranked service are separate build settings.

## Local inference

In Settings, download or import the pinned 396,705,472-byte Qwen3-0.6B Q4_K_M GGUF. Installation verifies SHA-256 and can resume supported HTTP downloads. In the editor use a new English or Korean sentence with a starting reference, an exact percent and a USDC amount. Confirm the proposed direction, threshold and order size before progressing. The manual fields work offline. The on-device AI can also act one round at a time in the recorded market experiment. Personal and judge live matches accept on-device decisions while their detail screen is open, when the local judge service is running.

## Simulation and fairness

The native app never imports a private key. Practice fills use previously captured exact-size, same-round Jupiter quotes. A quote already includes its route costs. The modeled chain fee is zero. A missing or size-mismatched quote yields an unfilled order. A fixed common basket is required for weekly comparisons. Personal replays use the chosen practice amounts or a read-only public wallet snapshot. Per-match results store the snapshot, configured thresholds, strategy parent and capture period. Chain Memo proof and Ed25519 enrollment are separate from simulated positions.

The first launch follows the phone's Korean or English language preference. Use **Settings → 한국어 / English** to switch. Market evidence keeps provider event identifiers, UTC timestamps, proof hashes and source-native reason codes intact.

## Android verification

Run `./gradlew :app:testReleaseUnitTest :app:lintRelease`. The tests exercise both server ledger vectors from the bundled `engine-golden.json`, a first crossing with no quote and a later recross, decimal bounds, direction of the drop, and canonical JSON for a signed challenge. On Windows with JDK 17, use an ASCII path for Gradle's cache if its generated worker argument file cannot load `GradleWorkerMain`. The tests can also run with JUnitCore using the project's compiled unit-test runtime classpath.
