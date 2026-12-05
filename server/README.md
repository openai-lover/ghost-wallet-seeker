# Ghost Wallet server

A single Node.js process verifies wallet messages, records timestamped market observations, obtains read-only swap quotes, and maintains independent simulated portfolios. Use Node **24.22.3**. TypeScript runs with Node's built-in type stripping. SQLite, Ed25519 and HTTP use Node standard libraries. The runtime dependency lock contains zero third-party packages.

## Run locally

Run these commands in this directory. The default bind address is loopback and the database is created under `.private/`.

```sh
node --test test/server.test.ts test/deploy.test.ts
node src/main.ts
```

Open `http://127.0.0.1:8787/v1/health`. For a developer test with a USB-connected Android device or emulator, run `adb reverse tcp:8787 tcp:8787` and select the loopback URL in the app's service settings. This optional path exercises the competitive server. The bundled offline recording works independently.

For custom settings, copy `.env.example` to `.env` and start with `node --env-file=.env src/main.ts`. An operator can supply a CoinGecko Demo or Pro key and an optional Jupiter key here. Without keys the server uses GeckoTerminal's public API and Jupiter's quote-only Swap v2 endpoint.

## Public judge service

The [Compose deployment](compose.yaml) runs one judge process and a Caddy HTTPS endpoint on an existing Linux host with Docker Compose v2.20 or newer, a persistent system disk, public inbound TCP ports 80 and 443, and a DNS name pointed to the host. An existing always-on free-tier VM with these capabilities can run the same configuration. Hosting and domain charges depend on the owner's plan. The configuration itself provisions no cloud resources. [Automatic HTTPS](https://caddyserver.com/docs/quick-starts/https) · [Volume persistence](https://docs.docker.com/engine/storage/volumes/)

1. Set `JUDGE_HOST` to the actual DNS hostname in a private `.env` in this directory. Set `APK_URL` to the public HTTPS APK download. The included certificate fingerprint matches the Ghost Wallet release signing identity. Set `ANDROID_CERT_SHA256` when building with your own signing key.
2. Run the following commands in this directory on the host.

   ```sh
   docker compose config --quiet
   docker compose up -d --build
   docker compose ps
   ```

3. From another internet connection run `node check-public.ts https://YOUR-HOST`. It checks the public TLS connection, response types, backend clock, app-to-domain association and a recent mainnet SOL/USDC observation. A stale or unavailable feed fails the check and can be retried after a fresh trade. For a rotated signing identity pass its colon-delimited SHA-256 as the second argument. This check reads public routes. Android wallet consent and signature verification require a separate phone run.
4. For a public competitive build set the APK's default service URL to this HTTPS origin and build with `-PghostLinkHost=YOUR-HOST` when serving the app's share links and MWA identity from the same host. Install on a phone using cellular data or independent Wi-Fi, connect its wallet, authorize a fresh simulation message and open the verified match.

Caddy is the sole public listener. The judge accepts HTTP on its container's loopback interface. Both containers share that network namespace. Caddy overwrites the client address header used for rate limiting. The API allows 120 requests, 30 writes and four snapshot requests per client per minute. It returns HTTP 429 with a retry time once any allowance is exhausted. Concurrent market requests share one upstream fetch. After pool discovery, a live valuation uses one pool-trades request. A failed fetch yields HTTP 503 to all waiters. Missing observations keep rounds unvalued.

The named `judge_data` volume holds the database, its SQLite WAL and shared-memory files. Keep one instance on the same host for the minute scheduler. To update, rerun `docker compose up -d --build`. Before moving to another host, stop both containers, snapshot the complete judge volume and restore it there before startup. Keep the Caddy certificate volume across updates. The deployment contains private enrollment messages and match tokens in its database. Restrict backups to the operator. Public APKs, source releases and static video hosting use separate storage.

## Recorded match

The bundled operator practice match ran from **14:30:45 to 14:33:53 UTC on 5 December 2026**. On the first fresh observation, A spent 20 simulated USDC. Jupiter's net output was **0.357318655 SOL**. B waited for a 5% decline. At the next mark the A–B gap fell by **0.103913 USDC**. A finished **0.038579 USDC** ahead at the closing mark. Returns use quote net output and zero simulated chain fees. This short observation period has four decision rounds and one simulated fill. No third-party user or wallet transaction is involved.

`data/replay.json` contains the policy, opening basket, attributed observations, exact-quantity quote metadata, ledger, resulting portfolio marks, turning point, provider request URLs, request/receive times, source-response digests, and a digest of the private capture. The Android asset is byte-identical. A public two-token price lookup, top pools lookup, selected Orca SOL/USDC pool trades, 48 hourly OHLCV bars and both 20 and 40 USDC quote sizes returned usable live responses. The history call serves as an independent API capability check. Its candles play no role in filling orders. The package carries derived match evidence for viewing in the product. Raw provider feeds stay out of the distributable.

To create a new real recording, run the following commands. Capture takes approximately three minutes and selects the first supported top pool with SOL as base and native Circle USDC as quote. Four rounds are scheduled 61 seconds apart, each requesting its own quotes after receiving a market observation. Original market responses for a past time may have changed at the provider.

```sh
node src/capture.ts .private/new-recording
node src/export-replay.ts .private/new-recording/capture.json .private/derived-replay.json
```

The attribution is **On-chain data provided by GeckoTerminal** for the no-key feed, and **Powered by CoinGecko API** for the keyed feed. Reassess display and redistribution rights before changing how external consumers access the service. [Attribution guide](https://brand.coingecko.com/resources/attribution-guide) · [API licensing](https://support.coingecko.com/articles/1043089972-what-are-the-differences-between-commercial-and-custom-licenses) · [Source pool](https://www.geckoterminal.com/solana/pools/Czfq3xZZDmsdGdUyrNLtRhGc47cXcZtLG4crryfu44zE) · [Jupiter quotes](https://developers.jup.ag/docs/swap)

## Service contract

All timestamps in the live API are UTC epoch milliseconds. The display recording also provides ISO 8601 UTC strings. SOL is counted in lamports, USDC in millionths. All token quantities and prices are decimal integer strings.

| Route | Request or result |
| --- | --- |
| `GET /v1/market` | Latest supported SOL/USDC pool mark, observation/receipt times, source attribution and freshness. Requests are coalesced and cached for 30 seconds. An unavailable feed yields HTTP 503. |
| `POST /v1/snapshots` | With user consent send `{wallet,network}`, choosing `solana-mainnet` or `solana-devnet`. Returns a private ID, native plus wrapped SOL, USDC, excluded mint count, exact finalized slot and receipt time. One retry resolves a slot race. Unsupported assets, frozen balances and stake accounts stay outside the tradable basket. |
| `POST /v1/challenges` | Send base58 `wallet`, positive `thresholdABps` and `thresholdBBps`, and `orderMicros` of 10000000, 20000000 or 40000000. Optional `mode` is personal (7 days), judge (10 minutes), or weekly (the next Monday UTC season). An optional `sourceSnapshotId` selects the signer's private copied basket for personal/judge mode. Optional `sourceStrategyVersion` refers to an existing public strategy hash. |
| `POST /v1/enrollments` | Sign the exact UTF-8 `message` returned with the challenge. Send `{id,signature}` using standard base64. A verified receipt contains the new match ID and manifest commitment. The nonce is consumed atomically with match creation. An already-used nonce yields 409, an expired one 410. |
| `GET /v1/enrollments/{id}` | Recover enrollment status following an interrupted response. Add `Authorization: Signature <original base64 signature>` to recover the private receipt and personal AI token. |
| `GET /v1/matches/{id}` | Server schedule, locked manifest, three portfolios, individual decisions, unfilled reasons, ledger changes, drawdown, valuation and turning point. Personal match IDs are random private access capabilities. Keep them out of shares. |
| `GET /v1/matches/{id}/ai-context` | Personal/judge matches only. Once a fresh round is committed, obtain the observation time, cutoff, opening/current price, available balances, mint IDs, allowed actions, exact sizes, input hash, next round ID and deadline. |
| `POST /v1/matches/{id}/ai-decisions` | Send `{inputHash,roundId,action,amountAtoms,reason}` with `Authorization: Bearer <aiToken>`. The private model can buy 20 USDC, sell 0.1 SOL or hold with amount 0. A choice is locked before the next minute and valued only in that future round. Missing decisions produce HOLD. Changed duplicates, stale context, unknown actions and overspending are rejected. |
| `POST /v1/ai/quote` | Read-only fixed-size preview for BUY/SELL. Send `{action,amountAtoms}` using the two allowed sizes. A fresh post-decision quote is fetched separately for actual simulated booking. |
| `GET /v1/league?start=<ms>` | Current weekly UTC season by default, its rows and next enrollment season. Every entrant uses four SOL and 400 USDC. Returns an empty array for a season without entrants. |
| `GET /v1/strategies/{hash}` | Public rules, immutable version hash and optional parent. A challenge can fork this version into a new match. |
| `GET /v1/replays`, `GET /v1/replays/{id}`, `GET /v1/staking` | Offline artifact index and recorded practice examples. |
| `GET /share/recorded`, `/share/strategy/{hash}`, `/share/match/{weeklyId}` | Read-only previews. A private match ID returns 404 from the share route. When configured, `APK_URL` is the HTTPS installation link and `/.well-known/assetlinks.json` serves the Android association. |

## Clocks, fills and reproducibility

The first fresh mark after start establishes the opening reference. The latest qualifying pool trade supplies both legs of the mark and its source timestamp. A trade older than two minutes pauses valuation and new decisions. An actual Jupiter quote must match the input and output mints, input amount, cluster, deadline and action; the deadline is the earlier of provider expiry and ten seconds after request. Fees included in quoted output are charged once. Native SOL and wSOL are represented as one simulated SOL unit. Private snapshots use verified cluster-specific USDC mints. [Circle contract registry](https://developers.circle.com/stablecoins/usdc-contract-addresses)

Crossings compare integers before rounding. Each rule gets one crossing attempt, including an unfilled attempt. In a price gap both ghosts can cross independently and use the same eligible size quote. A simulated fill books both asset deltas together. Duplicate rounds reuse their original record. A missed server round stays missing. Mark gaps are differences of the two full portfolios, and the turning point is the largest absolute change in a gap between consecutive recorded valuations. A prior divergent action is linked separately.

Weekly final ranking requires a complete series of fresh one-minute marks and a valid terminal SOL liquidation estimate for that exact remaining quantity. Scores use marked return, then smaller maximum drawdown, then shared rank. Private/judge/replay results use separate modes. Public AI entries are disabled. A server outage, stale mark or missing terminal estimate leaves the affected results provisional. The server has no generic trade submission or arbitrary upstream proxy.

`data/golden.json` covers exact arithmetic and first-crossing boundaries and is shared with Android. `data/signature-vector.json` contains a public offline test vector and its signed manifest. Canonical JSON sorts object keys, preserves array order, uses UTF-8 with no extra whitespace, and admits only strings, safe integers, booleans and null. The signed payload commits to the manifest hash, signer, domain, environment, cluster, rules, version hashes, schedule, nonce and expiry. The local database holds verification proofs. Public previews omit addresses, wallet balances and private notes.

Run `node --test test/server.test.ts` for deterministic checks. To perform a fresh end-to-end smoke test using public read-only data, run `node test/live-smoke.ts .private/live-smoke-report.json` after starting the regular service once or making the output directory. The smoke test starts its own temporary service and identity, waits for real server-clock rounds, and submits one predetermined decision. Its reported software signature and action cover the server API. MWA and local model validation require separate Android evidence.
