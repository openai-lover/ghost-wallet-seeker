# APK-only match and strategy confirmation

The Android JVM regression run passed **21 tests** across the first match (8), shared practice engine (9), widget (2) and strategy confirmation (2). The original standalone rule guard also passed its 15 checks. These runs used JUnit 4.13.2, JDK 17 and the release code. The market responses and temporary wallet keys in the first-match tests are controlled fixtures.

## Wallet and market behavior

| Case | Observed fixture result |
|---|---|
| Real Ed25519 signature from a temporary test identity | Verification succeeds. A damaged signature, a different match ID, a changed amount or a changed drop fails verification. |
| Immediate opening and later comparison | A buys against the exact-input quote. The next mark is eligible after 60 seconds. A 50 → 51 USDC/SOL move with a 20 USDC opening buy of 0.4 SOL leaves A ahead by 0.4 USDC. A completed match accepts no new round. |
| Dip rule crosses | A fresh quote fills B; a missing quote leaves B's cash intact and records an unfilled decision. |
| Stale, repeated, future-dated or unavailable observations | The match stays open with its prior ledger. Backoff suppresses immediate repeat calls. |
| Wrong mints, inaccurate amounts, expired, executable and zero-output quotes | The opening round stays pending. |
| Official CoinGecko price check | SOL/USD divided by USDC/USD is compared to the pool trade. Both timestamps must be fresh. A discrepancy above 5% blocks the mark before requesting a fill. |
| GeckoTerminal rate limit at opening | Fresh official CoinGecko prices can open the match, with their own source and two timestamps. Subsequent marks stay on this basis and require new observations for both assets. |

The wallet signs a private simulation message. The application uses a Mainnet MWA session with no transaction or funds transfer. Each match uses two real observations if providers are available. The second observation is collected on or after the one-minute window while the match is open. A later return to the app can produce a later close time. This private match runs independently of the hosted competitive league. [First-match tests](../android/app/src/test/java/dev/ghostwallet/PocketMatchTest.kt)

## Literal-number confirmation

The historical Seeker evaluation contains 36 retained Qwen outputs. Replaying all 36 through the updated Android guard preserved every prior automatic verdict. Raw Qwen semantics matched 12 of 36; validation yielded the expected automatic outcome for 34 of 36. No incorrect automatic order reached review.

Two Korean inputs used an explicit supported rule but the model changed its numbers. Both still require a human choice. The editor can now offer the exact values from the original sentence with an explicit confirmation button. A model mismatch alone leaves the previous fields untouched.

| Case | Values in the sentence | Actual stored model output | New optional manual confirmation |
|---|---|---|---|
| ko02 | 10% and 12.50 USDC | `BUY_DIP\|4\|12` | 10% and 12.5 USDC |
| ko03 | 5.01% and 19.25 USDC | `BUY_DIP\|5\|19.25` | 5.01% and 19.25 USDC |

Only fully matched single-buy sentences with valid units, a supported reference, a valid amount and valid percentage precision can provide a suggested pair. The tests also cover an unseen 6.74% and 32.80 USDC sentence, negation, selling, input over the cap, excess precision, other assets and a different reference. These are JVM guard tests over stored model outputs. The historical raw-model measurement is unchanged. [Guard replay test](../android/app/src/test/java/dev/ghostwallet/ai/RuleEvidenceTest.java) · [Original Seeker model outputs](ai/evaluation.json)
