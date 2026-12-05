# Ghost Wallet

**Same wallet. Different decisions.** Give two simulated portfolios the same opening SOL and USDC. Change an entry rule, see the first different decision and follow its effect through the next valuation.

[Install the signed Android APK](releases/GhostWallet-0.1.0-release.apk) · [SHA-256](releases/GhostWallet-0.1.0-release.apk.sha256) · [Watch the 2:45 demo](media/Ghost-Wallet-demo.mp4) · [Verification record](evidence/acceptance.md)

## First minute after installation

1. Open **Explore a recorded match**. The recording works offline on first launch. Compare the opening buy with the other ghost's HOLD. Tap **Open turning point** to see how the gap changed at the next observation.
2. Select **Create a ghost → Use practice assets**. Try **0.50%** and **1.00%**, with **20 USDC** per ghost. In **Compare ghosts → Start private replay**, only the first threshold crosses on this recording. With 5% and 10% both ghosts wait. **My ghosts** keeps earlier matches.
3. For local inference, open **Settings → Download model** or **Import model file**. Select the Qwen GGUF from the separate offline pack. Try “If SOL falls 6.35% from the opening price, buy 20 USDC.” Inspect the proposal, set the second threshold and compare. Installation and the 396.7 MB model transfer are separate from the first-minute walkthrough.

English is the default. Select **Settings → 한국어** for Korean UI. The recorded match and private replay require neither a wallet nor a running backend. [한국어 시작 안내](docs/start-ko.md)

## Install and sign

The APK targets Android 9 and later and includes native inference for ARM64 and x86-64. Open the APK on the device, or use Android Platform Tools for the USB judge path. The service runs on a computer with Node.js 24.22.3. It binds to that computer's loopback interface. Start it in one terminal.

```sh
cd server
node src/main.ts
```

From the repository root in another terminal, with one Android device connected, run:

```sh
adb install -r releases/GhostWallet-0.1.0-release.apk
adb reverse tcp:8787 tcp:8787
```

Install the official **fakewallet-v1-release.apk** on a test device or emulator. The v2.2.1 asset used in QA has SHA-256 `ba0b09ef332ef74dcf80144376cfd08607fbfc7d706391a852dc35953ea088af`. In Ghost Wallet, use **Settings → Test and save connection**. Open a comparison with a supported live size (10, 20 or 40 USDC), choose **Judge · 10 minutes**, connect, review the enrollment and sign. The signed message commits the match settings. The service issues a one-use nonce, verifies Ed25519, then opens the new match. The optional Devnet Memo action is separate and requires Devnet fee funds. [Official Fake Wallet release](https://github.com/solana-mobile/mobile-wallet-adapter/releases/tag/v2.2.1)

No public judge-service host is configured. For a remote deployment, use an owner-controlled HTTPS endpoint, persistent storage and an associated Android App Links domain. Restore the USB port forward after reconnecting. Server configuration goes in a local copy of [the environment example](server/.env.example). [Service setup](server/README.md) · [Android build and template provenance](android/README.md)

## How CoinGecko API is used

The service retrieves Solana token prices, candidate pools, pool trades and OHLCV. In the no-key run, the CoinGecko-operated GeckoTerminal API supplied the live data. The selected pool's trade gives both the SOL/USDC mark and its observation time. The optional CoinGecko Demo/Pro credentials stay on the server. Jupiter's amount-specific output quote supplies the simulated fill; stale marks, expired quotes and missing routes have explicit outcomes. The four-round recorded match includes derived events, source URLs, receive/observe times and hashes. [On-chain data provided by GeckoTerminal](https://www.geckoterminal.com) · [Recorded evidence](server/data/replay.json)

## How Solana Mobile is used

The official CLI created the Kotlin Compose starter. Mobile Wallet Adapter connects a Devnet account and signs the exact enrollment message. Personal wallet snapshots use read-only Solana RPC. The APK has no private-key import or Mainnet transaction submission path. An optional Devnet Memo records the strategy commitment. The standard local test setup uses an unpublished development domain and Fake Wallet can display a domain-verification warning. That identity check is separate from the backend's verification of the enrollment signature. [Mobile Wallet Adapter](https://docs.solanamobile.com/solana-mobile-stack/mobile-wallet-adapter)

## Local inference

Qwen3-0.6B Q4_K_M runs on the CPU through llama.cpp and JNI. The preferred input is one SOL buy from the opening price with a specific threshold and USDC amount. Raw model records pass through amount, direction, reference, precision and scope checks. A manual editor handles additional wording and ambiguous cases. The discretionary AI has a separate BUY/SELL/HOLD path, with an observed market summary, bounded quantities and balance checks. [Install and rebuild the model](docs/local-inference.md) · [36-case Seeker evaluation](evidence/ai/evaluation.json)

## Simulation and fairness

Ghosts start with equal quantities per match. The ledger works in atomic units. Replays are separate from live rankings. Fees quoted in router output are counted once, with zero additional simulated chain fees. The backend controls the clock and recomputes verified rounds. The weekly league uses a common basket. The private seven-day mode and ten-minute judge mode have separate manifests. Missed eligible AI submissions resolve to HOLD. Missing valuations can keep a result provisional.

The included recording lasted 3 minutes 8 seconds. A spent 20 USDC for 0.357318655 simulated SOL at open. B waited for a 5% drop. At the next mark the difference fell by 0.103913 USDC. At the final mark A remained ahead by 0.038579 USDC. The staking exercise separately compares one observed reward of 0.001167584 SOL with a liquid holding. In the thin-pool example, the pool reported roughly USD 199 of liquidity; a position marked near USD 20 had an unconfirmed exit quote and retained its token balance. [Recompute the engine](server/README.md) · [Stake reward](server/data/staking.json) · [Thin-pool observation](server/data/liquidity.json)

## What was built during the hackathon

Ghost Wallet's app, market collector, match engine, enrollment service, native model adapter, input validation, generated artwork, replay, result export and judge evidence were built for this project in December 2026. The Android toolchain, official Kotlin starter, published llama.cpp source and pretrained Qwen weights are external inputs. A previously downloaded copy of the pinned Qwen file was verified and used for the separate model pack. The project has no public league participants or measured user retention.

## Screens from the working app

| Seeker home | Offline strategy comparison |
|---|---|
| ![Seeker home screen](media/01-home.png) | ![Two thresholds on the same starting basket](media/02-compare.png) |
| **Recorded turning point** | **Verified Devnet enrollment** |
| ![Ledger-linked turning point](media/03-turning-point.png) | ![Verified test-wallet enrollment](media/04-enrollment.png) |

The demo combines actual Seeker and Android emulator captures with English narration and captions. Its date, build coverage and test limits appear in the [QA record](evidence/acceptance.md). [English captions](media/demo.en.srt) · [Thumbnail](media/thumbnail.jpg) · [Actual exported result card](media/result-card.png) · [Art inventory and generation prompts](art/README.md) · [Track and submission copy](docs/track.md)
