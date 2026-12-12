# Public judge page and Android identity

The [project](https://ghost-wallet-seeker.vercel.app/) links to the signed Android 0.4.0 release and its matching source archive. [Watch the film](https://ghost-wallet-seeker.vercel.app/watch.html) for a guided demo. Releases 0.3.0 and 0.4.0 have separate APK, checksum and source URLs so earlier download links stay valid.

The interactive portfolio example replays [four recorded SOL/USDC observations](../android/app/src/main/assets/market-replay.json) from December 5. A rule can trigger once, at the first qualifying saved observation. The [Seeker recording](../evidence/release-0.4.md) shows a separate signed match on December 12. Its three screenshots come from `../docs/media`. For a standalone site deployment, stage those PNGs here before building. The English demo opens on YouTube. The original direct video file remains available for older links.

The verified rule link opens the editor on Android or shows the rule on the web. The only URL parameter is the dip threshold, an integer number of basis points. Opening the URL cannot trade or sign.

Before publishing, stage each signed APK and matching checksum alongside its source ZIP. Build with the command below. The source ZIP includes the Android application, server, documentation and evidence. It excludes release binaries, the website, caches, signing material and the film.

Use this directory as the Vercel project root. The build command is `node build.mjs`. It writes Vercel Build Output API v3 static assets and their content-type metadata. The site uses no secrets, database or function. The optional competitive league runs separately.

Keep the certificate fingerprint in the Digital Asset Links file tied to the APK signing certificate. Inspect the origin with:

```sh
curl -I https://ghost-wallet-seeker.vercel.app/.well-known/assetlinks.json
```

The final response should have status 200, no redirect, and an exact `Content-Type: application/json` header. Solana Mobile Fake Wallet v2.2.1 rejects the same body when a charset parameter is present. The icon at `/icon.png` is part of the Mobile Wallet Adapter identity.
