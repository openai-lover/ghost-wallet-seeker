# Public judge page and wallet identity

The [judge page](https://ghost-wallet-seeker.vercel.app/) links to the signed GitHub release. The [video player](https://ghost-wallet-seeker.vercel.app/watch.html) serves the public MP4 and captions on the same origin.

Use this directory as the Vercel project root. The build command is `node build.mjs`. It writes Vercel Build Output API v3 static assets and their content-type metadata. The site uses no secrets, database or function. The optional competitive league runs separately.

Keep the certificate fingerprint in the Digital Asset Links file tied to the APK signing certificate. Inspect the origin with:

```sh
curl -I https://ghost-wallet-seeker.vercel.app/.well-known/assetlinks.json
```

The final response should have status 200, no redirect, and an exact `Content-Type: application/json` header. Solana Mobile Fake Wallet v2.2.1 rejects the same body when a charset parameter is present. The icon at `/icon.png` is part of the Mobile Wallet Adapter identity.
