import test from 'node:test'
import assert from 'node:assert/strict'
import {setTimeout as delay} from 'node:timers/promises'
import type {AddressInfo} from 'node:net'
import {service} from '../src/main.ts'
import {market,SOL,USDC} from '../src/market.ts'

async function localJudge(t: any, trustProxy = false) {
  const app = service(':memory:', 'judge.example.test', trustProxy)
  await new Promise<void>(done => app.server.listen(0, '127.0.0.1', done))
  t.after(async () => {
    app.server.closeAllConnections()
    await new Promise<void>(done => app.server.close(() => done()))
    app.store.db.close()
  })
  return {app, origin: 'http://127.0.0.1:' + (app.server.address() as AddressInfo).port}
}

test('Concurrent failed upstream reads share one fetch and every HTTP caller receives 503', async t => {
  const {app, origin} = await localJudge(t)
  const realFetch = globalThis.fetch
  let release!: () => void
  const gate = new Promise<void>(resolve => { release = resolve })
  let attempts = 0
  t.mock.method(globalThis, 'fetch', async () => {
    attempts += 1
    await gate
    throw Error('market feed unavailable')
  })
  let requests = 0
  const received = new Promise<void>(resolve => {
    app.server.on('request', () => { if (++requests === 2) resolve() })
  })
  const responses = Promise.all([realFetch(origin+'/v1/market'), realFetch(origin+'/v1/market')])
  try {
    await Promise.race([received, responses, delay(3000, undefined, {ref:false})])
  } finally {
    release()
  }
  for (const r of await responses) {
    assert.equal(r.status,503)
    assert.equal((await r.json()).error,'market_unavailable')
  }
  assert.equal((await realFetch(origin+'/v1/market')).status,503)
  assert.equal(attempts,1)
})

test('Snapshot allowance is per client behind the configured local proxy', async t => {
  for (const proxy of [false,true]) {
    const {origin} = await localJudge(t, proxy)
    const post = (address: string) => fetch(origin+'/v1/snapshots', {
      method:'POST',headers:{'x-real-ip':address},body:'{}'
    })
    for (let i=0;i<4;i++) assert.equal((await post('192.0.2.4')).status,400)
    const limited=await post('192.0.2.4')
    assert.equal(limited.status,429)
    assert.ok(Number(limited.headers.get('retry-after')) > 0)
    assert.equal((await post('192.0.2.5')).status,proxy?400:429)
  }
})

test('Digital Asset Links uses the exact JSON content type required by the Solana Android verifier', async t => {
  const {origin} = await localJudge(t)
  const response = await fetch(origin + '/.well-known/assetlinks.json', {redirect:'error'})
  assert.equal(response.status,200)
  assert.equal(response.headers.get('content-type'),'application/json')
  assert(Array.isArray(await response.json()))
})

test('A live valuation uses one pool trade request per update after discovery', async t => {
  const queries:string[] = []
  const tradedAt = Date.now()-1000
  t.mock.method(globalThis, 'fetch', async (url: string) => {
    const path = new URL(url).pathname
    queries.push(path)
    if (path.endsWith('/pools')) return Response.json({data:[{attributes:{address:'pool'},
      relationships:{base_token:{data:{id:'solana_'+SOL}},quote_token:{data:{id:'solana_'+USDC}}}}]})
    assert(path.endsWith('/trades'))
    return Response.json({data:[{attributes:{block_timestamp:new Date(tradedAt).toISOString(),
      from_token_address:SOL,to_token_address:USDC,from_token_amount:'0.1',to_token_amount:'8.50'}}]})
  })
  const a = await market()
  const b = await market()
  assert.equal(a.status,'fresh')
  assert.equal(b.priceMicros,'85000000')
  assert.equal(b.observedAt,tradedAt)
  assert.deepEqual(queries.map(q=>q.split('/').at(-1)),['pools','trades','trades'])
})
