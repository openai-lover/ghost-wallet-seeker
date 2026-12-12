# Android 0.4.0 release verification

App ID dev.ghostwallet. Version code 4.

* SHA-256 of the signed APK is 10f989b42c9ee902b4a16f94a5788324e52bc0f085bf3e12b14a16d366906c52.
* APK Signature Scheme v2 passed and the certificate fingerprint matched the Android App Links association.
* 53 Android JVM tests passed using release classes. Release lint reported 0 errors and 38 warnings. After a stale Kotlin stdlib-common metadata check, the offline Gradle 8.13 build was run with --write-locks. The resulting app lock was identical to the checked-in lock.
* 22 server tests passed using Node 24.22.3 in-process. This covers handlers, SQLite and cryptography. Network sockets, TLS and a live league server were outside this check.
* New matches wait at least 60 seconds on the device and require 60 seconds between market observations. Both USD feeds must advance for a CoinGecko ratio. Existing matches retain the rules that were signed.
* Long-term portfolios count saved observations only. A weekly comparison needs a saved baseline seven to eight days before the latest price. User retention has yet to be measured.

## Physical Seeker recording · December 12, 2026

The [English demo](https://ghost-wallet-seeker.vercel.app/watch.html) shows the signed 0.4.0 release on a Solana Seeker running Android API 36. The update kept the previous match. Starting a 1,000 USDC paper portfolio from that match and adding a 5% rule alongside the 3% rule produced [these four ghosts](../docs/media/ghost-home.png). Buy and hold led cash by 6.21 practice USDC at that check. The weekly report showed the change since the start because the history was less than a week old.

For a new match, Solana Mobile Fake Wallet reported **Verification successful** for the Ghost Wallet origin. Its test account signed one off-chain message via Mobile Wallet Adapter. The [device verified the Ed25519 signature](../docs/media/ghost-verified.png) over the rules before taking the first price. Prices and the result are local calculations and are outside the signed message. There was no transaction, swap or transfer.

| Market time (UTC+9) | GeckoTerminal SOL/USDC | CoinGecko reference | Action |
| --- | ---: | ---: | --- |
| 23:06:52 | 58.078174 | 58.125155 | A simulated spending 20 USDC for 0.344283171 SOL using a Jupiter quote. B held cash. |
| 23:08:00 | 58.052211 | 58.132618 | The close was above B’s 57.787783 threshold. B kept the cash. |

The observations were 68 seconds apart. With the same starting portfolio of 4 practice SOL and 400 USDC, A finished at 632.195243 and B at 632.208844 USDC. [B led by 0.013601 USDC](../docs/media/ghost-match.png). To check the difference in micro-USDC, subtract floor(344283171 × 58052211 / 1000000000) from 20000000.

Replaying a 0.05% dip kept B in cash. A 0.01% dip would have triggered a buy. The app left that difference unknown because the original rule had required no closing quote. Both replays preserved the signed result.

See [the match engine](../android/app/src/main/java/dev/ghostwallet/PocketMatch.kt) and [the signature, tamper and timing tests](../android/app/src/test/java/dev/ghostwallet/PocketMatchTest.kt).

## Independent check of the release classes

We signed the 0.4.0 rules with a disposable Ed25519 test key. The verifier accepted the correct signature and rejected a one-bit change. We reused the prices and quote from a December 12 Seeker match in synthetic timing cases. The app made no provider request at 59,999 ms. At 60 seconds of local time, market intervals of 0, 49 and 59 seconds all kept the match open. At 60 and 61 seconds it settled with a difference of 5,612 micro-USDC. These controlled inputs test the release code on the JVM. They do not represent additional live trades.
