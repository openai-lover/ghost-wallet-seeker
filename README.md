# Ghost Wallet

What did waiting cost? Sign two paper-trading rules with your Solana wallet, let the next minute of real SOL prices play out, then see which decision finished ahead and by how much.

[Download the signed Android APK](https://github.com/openai-lover/ghost-wallet-seeker/releases/download/v0.2.0/GhostWallet-0.2.0-release.apk) · [SHA-256](releases/GhostWallet-0.2.0-release.apk.sha256) · [Watch the demo](https://ghost-wallet-seeker.vercel.app/watch.html) · [Judge page](https://ghost-wallet-seeker.vercel.app/) · [한국어 안내](docs/start-ko.md)

## Try your first match on your phone

1. Install the APK on Android 9 or later. Open **Start a wallet match**. Use a phone with internet and an MWA-compatible Solana wallet that supports message signing. The private match requests a standard Solana mainnet wallet session for an off-chain message. An empty account is enough. Solana Mobile's [official test wallet](https://github.com/solana-mobile/mobile-wallet-adapter/releases/tag/v2.2.1) also works for judging.
2. Review the two rules. Both players start with 4 simulated SOL and 400 USDC. A buys 20 USDC of SOL at the open. B waits for a 0.50% drop at the closing observation. Select **Sign and start match** and approve the enrollment message in the wallet. The app verifies the Ed25519 signature on the phone. The wallet balance can be zero.
3. Keep the match open or return to it via **My ghosts**. After at least 60 seconds, the next eligible price settles the comparison. The receipt identifies the price source and times, quote and simulated result. If a current price or executable-size quote is missing, the app displays the reason and retries. **Race again** lets you sign a different threshold.

The first match uses public data. It needs no USB connection, PC, backend address, API key or AI model download. An optional home-screen widget opens the most recent signed match. Records stay on the phone. Weekly rankings are a separate service-backed competition.

## Explore the rest of the app

- **Explore a recorded match** works offline on first launch. Open **Turning point** to see the first buy and the change on the following observation. Try a private replay with 0.50% and 1.00% thresholds and 20 USDC per ghost.
- **Create a ghost** supports on-device English or Korean strategy entry. Download or import the optional 396.7 MB Qwen model. Try “If SOL falls 6.35% from the opening price, buy 20 USDC.” Inspect the numbers before accepting the draft.
- For the hosted competition, the service runs the clock, verifies enrollments, retains a league-wide ledger and ranks competitors. The deployment package is under [server](server/README.md). The local developer setup below serves this separate mode.

## Install and sign

For your first wallet-signed match, follow the three phone steps above. For development or an independently hosted league, start the Node.js 24.22.3 service.

```sh
cd server
node src/main.ts
```

From the repository root in another terminal, with one Android device connected, run:

```sh
adb install -r releases/GhostWallet-0.2.0-release.apk
adb reverse tcp:8787 tcp:8787
```

Install the official **fakewallet-v1-release.apk** on a test device or emulator. The v2.2.1 asset used in QA has SHA-256 `ba0b09ef332ef74dcf80144376cfd08607fbfc7d706391a852dc35953ea088af`. In Ghost Wallet, use **Settings → Test and save connection**. Open a comparison with a supported live size (10, 20 or 40 USDC), choose **Judge · 10 minutes**, connect, review the enrollment and sign. The signed message commits the match settings. The service issues a one-use nonce, verifies Ed25519, then opens the new match. The optional Devnet Memo action is separate and requires Devnet fee funds. [Official Fake Wallet release](https://github.com/solana-mobile/mobile-wallet-adapter/releases/tag/v2.2.1)

The APK's private first match works independently. A public weekly-league host is not configured in this release. For a remote deployment, use an owner-controlled HTTPS endpoint, persistent storage and an associated Android App Links domain. Restore the USB port forward after reconnecting. Server configuration goes in a local copy of [the environment example](server/.env.example). [Service setup](server/README.md) · [Android build and template provenance](android/README.md)

## How CoinGecko API is used

On the phone, a GeckoTerminal SOL/USDC pool trade supplies the opening and closing marks. The official CoinGecko simple-price endpoint supplies independent SOL/USD and USDC/USD observations. When both references are current, a difference over 5% with the pool blocks that mark. If the pool is unavailable at the start, the phone can use the fresh CoinGecko ratio for both observations. Each fill still requires a valid Jupiter quote for its exact size. [CoinGecko price API](https://docs.coingecko.com/reference/simple-price)

The optional league service retrieves Solana token prices, candidate pools, pool trades and OHLCV. In the no-key run, the CoinGecko-operated GeckoTerminal API supplied the live data. The selected pool's trade gives both the SOL/USDC mark and its observation time. The optional CoinGecko Demo/Pro credentials stay on the server. Jupiter's amount-specific output quote supplies the simulated fill; stale marks, expired quotes and missing routes have explicit outcomes. The four-round recorded match includes derived events, source URLs, receive/observe times and hashes. [On-chain data provided by GeckoTerminal](https://www.geckoterminal.com) · [Recorded evidence](server/data/replay.json)

## How Solana Mobile is used

The official CLI created the Kotlin Compose starter. The private first match uses Mobile Wallet Adapter to authorize the account and sign reproducible rule text. Google Tink verifies Ed25519 on the device. The signature and address stay in the private app archive. Mobile Wallet Adapter connects a Devnet account and signs the exact enrollment message. Personal wallet snapshots use read-only Solana RPC. The APK has no private-key import or Mainnet transaction submission path. An optional Devnet Memo records the strategy commitment. Android verifies the release signing identity through the site's Digital Asset Links record. Wallets control their own approval UI. [Mobile Wallet Adapter](https://docs.solanamobile.com/solana-mobile-stack/mobile-wallet-adapter)

## Local inference

Qwen3-0.6B Q4_K_M runs on the CPU through llama.cpp and JNI. The preferred input is one SOL buy from the opening price with a specific threshold and USDC amount. Raw model records pass through amount, direction, reference, precision and scope checks. A manual editor handles additional wording and ambiguous cases. The discretionary AI has a separate BUY/SELL/HOLD path, with an observed market summary, bounded quantities and balance checks. [Install and rebuild the model](docs/local-inference.md) · [36-case Seeker evaluation](evidence/ai/evaluation.json)

## Simulation and fairness

Ghosts start with equal quantities per match. The ledger works in atomic units. Replays are separate from live rankings. Fees quoted in router output are counted once, with zero additional simulated chain fees. The backend controls the clock and recomputes verified rounds. The weekly league uses a common basket. The private seven-day mode and ten-minute judge mode have separate manifests. Missed eligible AI submissions resolve to HOLD. Missing valuations can keep a result provisional.

The included recording lasted 3 minutes 8 seconds. A spent 20 USDC for 0.357318655 simulated SOL at open. B waited for a 5% drop. At the next mark the difference fell by 0.103913 USDC. At the final mark A remained ahead by 0.038579 USDC. The staking exercise separately compares one observed reward of 0.001167584 SOL with a liquid holding. In the thin-pool example, the pool reported roughly USD 199 of liquidity; a position marked near USD 20 had an unconfirmed exit quote and retained its token balance. [Recompute the engine](server/README.md) · [Stake reward](server/data/staking.json) · [Thin-pool observation](server/data/liquidity.json)

## What was built during the hackathon

Ghost Wallet's app, market collector, match engine, enrollment service, native model adapter, input validation, generated artwork, replay, result export and judge evidence were built for this project in December 2026. The Android toolchain, official Kotlin starter, published llama.cpp source and pretrained Qwen weights are external inputs. A previously downloaded copy of the pinned Qwen file was verified and used for the separate model pack. The project has no public league participants or measured user retention.

## Screens from the working app

| First launch | Rules before wallet approval |
|---|---|
| ![Home screen of a fresh Android install](media/phone-first-home.png) | ![The two paper portfolios and the signed rule](media/phone-first-rules.png) |
| **Final difference** | **Observations, reference prices and fill** |
| ![Ghost B finished 0.017621 USDC ahead](media/phone-first-result.png) | ![Price sources and both recorded actions](media/phone-first-ledger.png) |

The screenshots show the release APK on a fresh Android 16 emulator with the official Fake Wallet. Its signed first match settled from a GeckoTerminal pool, independent CoinGecko reference and a real 20 USDC Jupiter quote. [0.2.0 verification](evidence/release-0.2.md) · [UI event timestamps](evidence/fresh-android-first-match.json) · [Restart, cancellation and widget tests](evidence/pocket-recovery.md) · [Android build](evidence/android-v0.2-build.md) · [Signature, market and language tests](evidence/pocket-regression.md)

The 2:24 competition video follows a second signed match after publication. The wallet verified the app identity; A finished 0.008927 USDC ahead after two market observations 63 seconds apart. Separate shots show the optional model on the physical Seeker. [Download the video](media/Ghost-Wallet-verified-demo.mp4) · [English captions](media/verified.en.srt) · [Wallet verification and second match](evidence/pocket-domain.md) · [Result card](media/result-card.png) · [Art inventory](art/README.md) · [Submission copy](docs/track.md) · [0.1.0 verification archive](evidence/acceptance.md)
