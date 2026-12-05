# Ghost Wallet 0.2.0 judge verification

The release signing certificate matches version 0.1.0. The artifact is 36,688,538 bytes, SHA-256 `e45690e4883d544e819083f7de5860a6d8044d32f05a54984b378b060e5c1a5c`. The private first match uses a wallet-signed message, verified locally, two timed public price observations and a simulated fill. A separately hosted league can run longer competitions.

## Fresh installation on Android 16

Installed the release on a fresh x86-64 Android 16 emulator with the official Solana Mobile Fake Wallet available. The app package had been removed before installation. The app data, custom service address, AI model and authorization from the earlier candidate were absent. ADB issued QA taps and recorded the UI. The reverse-port list was empty and Android's global HTTP proxy was unset. Public DNS was supplied by the emulator's virtual network.

On the first launch, **Start a wallet match** opened the two rules. Fake Wallet separately requested account authorization and permission to sign the message. The app verified the signature and bought 0.366131104 simulated SOL for 20 USDC at the opening quote. The opening GeckoTerminal mark was 54.622590 USDC/SOL. CoinGecko's independent reference was 54.781658 USDC/SOL. At close the marks were 54.577116 and 54.785112, respectively. A and B both held at close. **Ghost B finished 0.017621 USDC ahead.** The result appeared about 81 seconds after the home screen was observed in this automated run. [UI event timestamps and final result](fresh-android-first-match.json)

An earlier candidate run signed successfully with broken emulator DNS and retained the pending match. The video of the successful run preserves Fake Wallet's app-domain verification warning as shown at the time. The app independently verified the signed message. [Watch the 2:18 demo](../media/Ghost-Wallet-demo.mp4)

## Test scope

Android verification covered signing, quote validation, provider disagreement, stale and repeated observations, integer accounting, UI recovery and the source-number confirmation. Server regression tests cover the optional service, including deployment checks. The raw bilingual model measurement remains 12/36 on the original fixed set; input validation prevented incorrect reviewable orders in those cases. Independent participant retention and a public seven-day league season have not been measured. [Android build](android-v0.2-build.md) · [Market and input validation tests](pocket-regression.md) · [Earlier physical Seeker league and model evidence](acceptance.md)
