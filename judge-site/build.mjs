import { copyFile, mkdir, writeFile } from 'node:fs/promises'
import { dirname, join } from 'node:path'

const files = ['index.html', 'watch.html', 'site.css', 'icon.png', 'ghosts.webp',
  'demo.mp4', 'demo-poster.jpg', 'demo.en.vtt', '.well-known/assetlinks.json']
const out = '.vercel/output'
for (const file of files) {
  const destination = join(out, 'static', file)
  await mkdir(dirname(destination), { recursive: true })
  await copyFile(file, destination)
}

// The Android wallet verifier compares the entire MIME type, including parameters.
const config = {
  version: 3,
  overrides: { '.well-known/assetlinks.json': { contentType: 'application/json' } },
  routes: [
    { src: '/(.*)', headers: { 'X-Content-Type-Options': 'nosniff',
      'Referrer-Policy': 'strict-origin-when-cross-origin' }, continue: true },
    { handle: 'filesystem' }
  ]
}
await writeFile(join(out, 'config.json'), JSON.stringify(config))
