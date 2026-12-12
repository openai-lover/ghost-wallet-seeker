# Ghost Wallet · Android 0.4.0

**What if I’d kept my SOL?** Keep a paper portfolio beside the choices you passed up. Each ghost starts with the same budget. Come back next week to see what waiting, holding or buying the dip would have been worth in USDC.

[Project page](https://ghost-wallet-seeker.vercel.app/) · [Watch the demo](https://ghost-wallet-seeker.vercel.app/watch.html) · [Download the 0.4.0 APK](https://ghost-wallet-seeker.vercel.app/GhostWallet-0.4.0-release.apk) · [SHA-256](https://ghost-wallet-seeker.vercel.app/GhostWallet-0.4.0-release.apk.sha256) · [Source ZIP](https://ghost-wallet-seeker.vercel.app/GhostWallet-0.4.0-source.zip)

**Recorded on Solana Seeker with the 0.4.0 release.** In the portfolio, buying and holding beat cash by 6.21 practice USDC. In a separate 68-second match, waiting beat buying by 0.013601 USDC. The phone verified the rules before the first price arrived.

| Four ghosts, one budget | Rules verified on Seeker | The signed match |
| --- | --- | --- |
| ![Cash, holding, and two different dip thresholds](docs/media/ghost-home.png) | ![Local Ed25519 verification of the match rules](docs/media/ghost-verified.png) | ![Ghost B kept the cash and finished ahead](docs/media/ghost-match.png) |

[Release verification and timing tests](evidence/release-0.4.md) · [Walkthrough for judges](docs/track.md)

## Try a decision

1. Choose **Create my portfolio**. Pick a budget and a dip, then **Start at current price**. Open **You** to buy or sell your entire paper position. Compare it with cash, buy-and-hold and up to eight named dip rules. No wallet is required.
2. Add a second ghost. Each rule buys once at the first qualifying saved price, including earlier samples. **Share a ghost** previews simulated returns and market times. The card omits your wallet, balance and custom names. A rule link carries only the dip percentage.
3. Enable the optional weekly reminder. **Weekly report** uses a saved price seven to eight days before the latest one. Until then it shows change since the start. Prices between checks, fees and slippage are excluded. The reminder does not fetch prices.

Already sold? In **What if I held?**, paste a Solscan or Solana Explorer link to a finalized SOL-to-USDC sale, or try a recorded example. The app sends the transaction ID to Solana Mainnet RPC and compares the fee payer’s net balance changes. Complex trades may be unsupported and some costs can remain in the estimate.

## How Solana Mobile is used

The native Kotlin and Compose app started from Solana Mobile’s [`kotlin-compose-minimal` template](android/README.md). Install on a Seeker or another 64-bit Android 9+ device with internet and a Mobile Wallet Adapter wallet supporting message signing. An empty account or the [official Fake Wallet](https://github.com/solana-mobile/mobile-wallet-adapter/releases/tag/v2.2.1) works for the private match.

1. Tap **Start a wallet match** → **Sign and start match**. Approve the off-chain rules message in a Mainnet wallet session. Ghost Wallet verifies the Ed25519 signature locally. No funds move.
2. Each ghost starts with 4 practice SOL and 400 USDC. A buys 20 USDC of SOL immediately. B buys only if the closing price meets the selected dip, initially 0.50%. Jupiter supplies size-specific quotes. If B qualifies without a usable quote, B keeps cash.
3. Keep the app open or return via **Resume signed match**. Inspect the two observations and the gap. **Test another dip** leaves the signed result intact.

## How CoinGecko API is used

The portfolio divides SOL/USD by USDC/USD from `/simple/price` and checks both update times. A fresh GeckoTerminal SOL/USDC pool trade is the fallback. Saved comparisons remain available when prices are stale.

Signed matches prefer the pool trade and cross-check against CoinGecko. A fresh disagreement above 5% blocks the observation. The opening source stays fixed. New matches require at least 60 seconds on the device and 60 seconds between market observations, including both price feeds when the ratio is primary. Delayed data can extend the match.

[Powered by CoinGecko API](https://www.coingecko.com/en/api) · [On-chain data provided by GeckoTerminal](https://www.geckoterminal.com/) · [Jupiter](https://jup.ag/)

## Build and run

Use JDK 17, Android SDK 36, Build Tools 35.0.0 and Platform Tools. Set `JAVA_HOME` and `ANDROID_HOME`. Use `gradlew.bat` on Windows.

```sh
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

[Release signing](android/README.md) requires your own keystore. Set `-PghostLinkHost=your.domain` for verified rule links on an associated domain. The portfolio and private match need no API key or server. The optional [Devnet league](server/README.md) requires a separate host and [server configuration](server/.env.example).

## Built since December 1, 2026

For the [Seeker track](https://superteam.fun/earn/listing/long-tail-seeker-mobile-apps-with-coingecko-data/), we built the Android app, market sampling, wallet matches and replay. Version 0.4.0 adds persistent ghosts, sale comparisons, weekly reviews, reminders and sharing. Portfolio records and private match proofs stay on this device. Sharing a comparison sends only the card and selected rule to the destination you choose. Weekly retention has yet to be measured.
