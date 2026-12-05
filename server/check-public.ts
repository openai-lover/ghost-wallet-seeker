import assert from 'node:assert/strict'
import {SOL,USDC} from './src/market.ts'

const origin = new URL(process.argv[2] || 'https://invalid.example')
const expectedCert = (process.argv[3] || '46:9F:EE:C4:63:12:25:10:11:93:19:51:56:7C:C8:63:F8:74:DF:9A:B2:B2:74:7D:B1:F0:F7:C7:B6:27:BD:F2').toUpperCase()
assert(process.argv[2] && origin.pathname==='/' && !origin.username && !origin.password && !origin.search && !origin.hash,
  'Supply the public judge HTTPS origin and optionally the APK signer SHA-256')
assert(origin.protocol==='https:' || (origin.protocol==='http:' && origin.hostname==='127.0.0.1'),
  'HTTPS is required on public hosts')
assert(/^(?:[A-F0-9]{2}:){31}[A-F0-9]{2}$/.test(expectedCert),'Invalid signing certificate fingerprint')

async function read(path: string) {
  const res = await fetch(new URL(path,origin),{signal:AbortSignal.timeout(25000),redirect:'error'})
  if (!res.ok) throw Error(path+' returned HTTP '+res.status+'. '+(res.status===503 ? 'The service or its live provider is unavailable.' : 'Check the public URL and access settings.'))
  const type = res.headers.get('content-type')
  if (path === '/.well-known/assetlinks.json') {
    assert.equal(type,'application/json','The Android wallet requires exactly application/json for Digital Asset Links.')
  } else {
    assert(type?.includes('application/json'),path+' must return JSON')
  }
  return res.json()
}

const [health,links,market] = await Promise.all([read('/v1/health'),read('/.well-known/assetlinks.json'),read('/v1/market')])
assert(health.ok===true && health.network==='solana-devnet','Unexpected judge health response')
assert(Math.abs(health.serverTime-Date.now())<60000,'Server clock differs by over a minute')
assert(links.some((a:any)=>a.relation?.includes('delegate_permission/common.handle_all_urls') &&
  a.target?.namespace==='android_app' && a.target.package_name==='dev.ghostwallet' &&
  a.target.sha256_cert_fingerprints.some((s:string)=>s.toUpperCase()===expectedCert)),'Android app association mismatch')
assert(market.marketNetwork==='solana-mainnet' && market.baseMint===SOL && market.quoteMint===USDC,'Unexpected market pair')
assert(market.status==='fresh' && market.observedAt<=market.receivedAt &&
  Date.now()-market.observedAt<=120000 && BigInt(market.priceMicros)>0n,'No fresh SOL/USDC valuation')
assert(market.attribution?.text && market.attribution?.url?.startsWith('https://'),'Missing data attribution')
console.log(JSON.stringify({checkedAt:new Date().toISOString(),origin:origin.origin,
  protocol:origin.protocol,certificate:expectedCert,attribution:market.attribution.text,
  observationTime:new Date(market.observedAt).toISOString(),status:'passed'},null,2))
