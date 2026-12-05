# Ghost Wallet 0.2.0 judge verification

The release signing certificate matches version 0.1.0. The artifact is 36,688,538 bytes, SHA-256 `e45690e4883d544e819083f7de5860a6d8044d32f05a54984b378b060e5c1a5c`. The private first match uses a wallet-signed message, verified locally, two timed public price observations and a simulated fill. A separately hosted league can run longer competitions.

## Fresh installation on Android 16

Installed the release on a fresh x86-64 Android 16 emulator with the official Solana Mobile Fake Wallet available. The app package had been removed before installation. The app data, custom service address, AI model and authorization from the earlier candidate were absent. ADB issued QA taps and recorded the UI. The reverse-port list was empty and Android's global HTTP proxy was unset. Public DNS was supplied by the emulator's virtual network.

On the first launch, **Start a wallet match** opened the two rules. Fake Wallet separately requested account authorization and permission to sign the message. The app verified the signature and bought 0.366131104 simulated SOL for 20 USDC at the opening quote. The opening GeckoTerminal mark was 54.622590 USDC/SOL. CoinGecko's independent reference was 54.781658 USDC/SOL. At close the marks were 54.577116 and 54.785112, respectively. A and B both held at close. **Ghost B finished 0.017621 USDC ahead.** The result appeared about 81 seconds after the home screen was observed in this automated run. [UI event timestamps and final result](fresh-android-first-match.json)

An earlier candidate run signed successfully with broken emulator DNS and retained the pending match. The video of the successful run preserves Fake Wallet's app-domain verification warning as shown at the time. The app independently verified the signed message. [Watch the 2:18 demo](../media/Ghost-Wallet-demo.mp4)

The completed match reopened after an app force-stop. Changing the next threshold to 1% and declining the new wallet signature preserved the original result and created no second signed match. The actual Android launcher widget showed the same difference and opened the original match. In a fresh wallet session following the domain fix, both Android and Fake Wallet verified the production identity. [Recovery and widget evidence](pocket-recovery.md) · [Post-publication wallet evidence](pocket-domain.md)

## Public artifact download

An unauthenticated HTTP client retrieved the APK, MP4, English subtitles and checksum via their release asset URLs. All four downloads matched the local bytes. The 138-second MP4 is 3,074,530 bytes, SHA-256 `7fffd9da62e50b04e2592d747b84c46583daf3dd06915e2934f8708032ea4323`. [Public release](https://github.com/openai-lover/ghost-wallet-seeker/releases/tag/v0.2.0)

Six unauthenticated production requests on the public judge site returned HTTP 200 and byte-identical files for the landing page, video player, Android asset links, app icon, English captions and MP4. The static deployment sets the asset links response MIME type to exactly `application/json`, as required by the verifier in the tested wallet. The landing page, video player, MP4 and identity document each returned HTTP 200 after that change.

The preferred competition cut shows the successful wallet domain check, message approval, quarter-minute excerpts of the live UI and the final difference from the same post-publication run. A bought 0.370227743 simulated SOL with 20 USDC. A finished 0.008927 USDC ahead of B. The observations were 63 seconds apart. The preferred file is 3,277,488 bytes, 144.021 seconds, SHA-256 `216b5ef078526ca3155c1f84159d011d8185cbd64e37c32c4597649653f06a58`. [Judge site](https://ghost-wallet-seeker.vercel.app/) · [Preferred video](https://ghost-wallet-seeker.vercel.app/watch.html) · [Wallet and second-race evidence](pocket-domain.md)

## Test scope

Android verification covered signing, quote validation, provider disagreement, stale and repeated observations, integer accounting, UI recovery and the source-number confirmation. Server regression tests cover the optional service, including deployment checks. The raw bilingual model measurement remains 12/36 on the original fixed set; input validation prevented incorrect reviewable orders in those cases. Independent participant retention and a public seven-day league season have not been measured. [Android build](android-v0.2-build.md) · [Market and input validation tests](pocket-regression.md) · [Earlier physical Seeker league and model evidence](acceptance.md)
