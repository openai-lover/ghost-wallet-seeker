import { copyFile, mkdir, writeFile } from 'node:fs/promises'
import { dirname, join } from 'node:path'

const files = ['index.html', 'watch.html', 'site.css', 'icon.png', 'crossroads.png',
  'demo.mp4', 'demo-poster.jpg', 'demo.en.vtt', 'demo.ko.vtt', '.well-known/assetlinks.json',
  'GhostWallet-0.3.0-release.apk', 'GhostWallet-0.3.0-release.apk.sha256',
  'GhostWallet-0.3.0-source.zip', 'GhostWallet-0.4.0-release.apk',
  'GhostWallet-0.4.0-release.apk.sha256', 'GhostWallet-0.4.0-source.zip', 'update.html']
const out = '.vercel/output'
for (const file of files) {
  const destination = join(out, 'static', file)
  await mkdir(dirname(destination), { recursive: true })
  await copyFile(file, destination)
}

for (const file of ['ghost-home.png', 'ghost-verified.png', 'ghost-match.png']) {
  const destination = join(out, 'static', file)
  try {
    await copyFile(join('..', 'docs', 'media', file), destination)
  } catch (error) {
    if (error.code !== 'ENOENT') throw error
    await copyFile(file, destination)
  }
}

// The Android wallet verifier compares the entire MIME type, including parameters.
const config = {
  version: 3,
  overrides: {
    '.well-known/assetlinks.json': { contentType: 'application/json' },
    'GhostWallet-0.3.0-release.apk': { contentType: 'application/vnd.android.package-archive' },
    'GhostWallet-0.3.0-release.apk.sha256': { contentType: 'text/plain' },
    'GhostWallet-0.3.0-source.zip': { contentType: 'application/zip' },
    'GhostWallet-0.4.0-release.apk': { contentType: 'application/vnd.android.package-archive' },
    'GhostWallet-0.4.0-release.apk.sha256': { contentType: 'text/plain' },
    'GhostWallet-0.4.0-source.zip': { contentType: 'application/zip' },
    'demo.mp4': { contentType: 'video/mp4' },
    'demo.en.vtt': { contentType: 'text/vtt' },
    'demo.ko.vtt': { contentType: 'text/vtt' }
  },
  routes: [
    { src: '/(.*)', headers: { 'X-Content-Type-Options': 'nosniff',
      'Referrer-Policy': 'strict-origin-when-cross-origin' }, continue: true },
    { src: '/share/ghost/?$', dest: '/index.html' },
    { src: '/v4/?$', dest: '/update.html' },
    { handle: 'filesystem' }
  ]
}
await writeFile(join(out, 'config.json'), JSON.stringify(config))
