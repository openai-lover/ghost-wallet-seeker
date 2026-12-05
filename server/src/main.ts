import { createServer } from 'node:http'
import { timingSafeEqual } from 'node:crypto'
import { existsSync, mkdirSync, readFileSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { isIP } from 'node:net'
import { pathToFileURL } from 'node:url'
import { market, quote, SOL, USDC, ATTRIBUTION } from './market.ts'
import { AI_AMOUNTS } from './player.ts'
import { openStore, Problem, seasonStart } from './store.ts'
import { readSnapshot } from './snapshot.ts'
import type { Mark, Quote } from './engine.ts'

const readData = (name: string) => {
  const url = new URL('../data/' + name + '.json', import.meta.url)
  if (!existsSync(url)) throw new Problem(404,'recording_unavailable')
  return JSON.parse(readFileSync(url,'utf8'))
}
export function service(file: string, domain='ghost-wallet.local', trustLoopbackProxy=false) {
  const store = openStore(file, domain)
  let cached: Awaited<ReturnType<typeof market>>|null = null
  let pending: ReturnType<typeof market>|undefined
  let lastAttempt = 0
  const privateQuotes=new Map<string,{started:number,promise:ReturnType<typeof quote>}>()
  async function previewQuote(body:any){
    if(!['BUY','SELL'].includes(body.action) || body.amountAtoms!==AI_AMOUNTS[body.action as 'BUY'|'SELL']) throw new Problem(400,'unsupported_exact_input')
    let cached=privateQuotes.get(body.action)
    if(!cached || Date.now()-cached.started>=5000){
      cached={started:Date.now(),promise:quote(body.action==='BUY'?USDC:SOL,body.amountAtoms)}
      privateQuotes.set(body.action,cached)
    }
    try{
      const q=await cached.promise
      if(Date.now()>=q.expiresAt)throw Error('expired')
      return q
    }catch{throw new Problem(503,'quote_unavailable')}
  }
  async function current(force=false) {
    if (pending) return pending
    if (!force && Date.now()-lastAttempt<30000) {
      if (!cached) throw new Problem(503,'market_unavailable')
      return { ...cached, status: cached.observedAt && Date.now() - cached.observedAt <= 120000 ? cached.status : 'stale' }
    }
    lastAttempt = Date.now()
    pending = market().then(mark => {
      cached = mark
      return mark
    }).catch(() => {
      cached = null
      throw new Problem(503,'market_unavailable')
    }).finally(() => { pending = undefined })
    return pending
  }
  let busy=false
  async function tick() {
    const bucket = Math.floor(Date.now()/60000)*60000
    const active = store.active(bucket)
    if (busy || !active.length || store.db.prepare('SELECT 1 FROM ticks WHERE id=?').get(bucket)) return
    busy=true
    try {
      let mark: Mark
      const quotes = new Map<string,Quote>()
      try {
        mark = await current(true)
        if (mark.status === 'fresh') {
          const amounts = new Map<string,string>()
          for (const row of active) for(const rule of JSON.parse(row.manifest).rules) amounts.set(rule.orderMicros,USDC)
          const choices=store.db.prepare('SELECT body FROM ai_choice WHERE tick=?').all(bucket)
          for(const row of choices){const c=JSON.parse(String(row.body)).choice;if(c.action!=='HOLD')amounts.set(c.amountAtoms,c.action==='BUY'?USDC:SOL)}
          await Promise.all([...amounts].map(async ([amount,mint]) => {
            try {quotes.set(amount,await quote(mint,amount))} catch { /* The crossing records an unfilled decision. */ }
          }))
        }
      } catch { mark={priceMicros:'0',status:'unknown',observedAt:null,receivedAt:Date.now()} }
      const now=Date.now()
      if (now >= bucket + 60000) return
      store.append(bucket,mark,quotes,now)
      const final=store.db.prepare("SELECT start,state FROM match WHERE league='weekly' AND end=?").all(bucket+60000)
      if(final.length){
        const amounts=new Set<string>()
        for(const r of final){const s=JSON.parse(String(r.state));amounts.add(s.a.basket.sol);amounts.add(s.b.basket.sol)}
        const insert=store.db.prepare('INSERT OR IGNORE INTO liquidation VALUES(?,?,?)'), season=Number(final[0].start)
        for(const amount of amounts){
          if(amount==='0'||Date.now()>=bucket+60000) continue
          try{
            const q=await quote(SOL,amount), at=Date.now()
            if(at<q.expiresAt && at<bucket+60000) insert.run(season,amount,JSON.stringify(q))
          }catch{ /* The published estimate remains unavailable and this row stays provisional. */ }
        }
      }
    } finally { busy=false }
  }
  const ips = new Map<string,{minute:number,count:number,writes:number,snapshots:number}>()
  const server=createServer(async (req,res)=>{
    const json=(code:number, body:any, contentType='application/json; charset=utf-8') => {
      res.writeHead(code,{'content-type':contentType,'cache-control':'no-store','x-content-type-options':'nosniff'})
      res.end(JSON.stringify(body))
    }
    try {
      const u=new URL(req.url??'/', 'http://localhost'), p=u.pathname
      const peer=req.socket.remoteAddress??'unknown'
      const fromLocalProxy=trustLoopbackProxy && ['127.0.0.1','::1','::ffff:127.0.0.1'].includes(peer)
      const forwarded=req.headers['x-real-ip']
      const ip=fromLocalProxy && typeof forwarded==='string' && isIP(forwarded) ? forwarded : peer
      const minute=Math.floor(Date.now()/60000)
      if (ips.size>256) for(const [k,v] of ips) if(v.minute!==minute) ips.delete(k)
      let quota=ips.get(ip)
      if(!quota || quota.minute!==minute) {quota={minute,count:0,writes:0,snapshots:0};ips.set(ip,quota)}
      if (++quota.count>120 || (req.method==='POST' && ++quota.writes>30) ||
          (req.method==='POST' && p==='/v1/snapshots' && ++quota.snapshots>4)) {
        res.setHeader('retry-after',String(60-Math.floor(Date.now()/1000)%60))
        throw new Problem(429,'rate_limited')
      }
      if (req.method==='GET') {
        if (p==='/v1/health') return json(200,{ok:true,network:'solana-devnet',serverTime:Date.now()})
        if(p==='/.well-known/assetlinks.json'){
          const cert=process.env.ANDROID_CERT_SHA256
          const valid=cert && /^(?:[A-Fa-f0-9]{2}:){31}[A-Fa-f0-9]{2}$/.test(cert)
          // Solana's Android wallet verifier compares the entire MIME value, including parameters.
          return json(200,valid?[{relation:['delegate_permission/common.handle_all_urls'],target:{namespace:'android_app',package_name:'dev.ghostwallet',sha256_cert_fingerprints:[cert.toUpperCase()]}}]:[],'application/json')
        }
        if(/^\/v1\/strategies\/[0-9a-f]{64}$/.test(p))return json(200,store.publicStrategy(p.split('/')[3]))
        if (p==='/v1/market') {
          const m=await current()
          return json(200,{status:m.status,marketNetwork:m.network,baseMint:m.baseMint,quoteMint:m.quoteMint,priceMicros:m.priceMicros,observedAt:m.observedAt,receivedAt:m.receivedAt,pool:m.pool,attribution:ATTRIBUTION})
        }
        if (p==='/v1/league') {
          const start=u.searchParams.has('start')?Number(u.searchParams.get('start')):seasonStart(Date.now())-604800000
          if (!Number.isSafeInteger(start)|| Math.abs(Date.now()-start)>730*86400000) throw new Problem(400,'invalid_season')
          return json(200,{...store.league(start),nextStart:seasonStart(Date.now())})
        }
        if (p==='/v1/staking') return json(200,readData('staking'))
        if (p==='/v1/liquidity') return json(200,readData('liquidity'))
        if (p==='/v1/replays' || p.startsWith('/v1/replays/')) {
          const r=readData('replay')
          if (p==='/v1/replays') return json(200,[{id:r.id,mode:r.mode,source:r.source,startUtc:r.startUtc,endUtc:r.endUtc}])
          if (p==='/v1/replays/'+r.id) return json(200,r)
        }
        if (/^\/v1\/matches\/[a-f0-9-]{36}$/.test(p)) return json(200,store.match(p.slice(12)))
        if (/^\/v1\/matches\/[a-f0-9-]{36}\/ai-context$/.test(p)) return json(200,store.aiContext(p.split('/')[3]))
        if (/^\/v1\/enrollments\/[a-f0-9-]{36}$/.test(p)) {
          // A challenge ID is a short-lived recovery capability for an interrupted wallet round-trip.
          const r=store.db.prepare('SELECT used,data FROM challenge WHERE id=?').get(p.slice(16)) as any
          if(!r) throw new Problem(404,'unknown_challenge')
          const matchId=r.used?JSON.parse(r.data).manifest.matchId:null
          if(matchId && req.headers.authorization?.startsWith('Signature ')){
            const saved=JSON.parse(String(store.db.prepare('SELECT verified FROM match WHERE id=?').get(matchId)?.verified))
            const given=Buffer.from(req.headers.authorization.slice(10),'utf8'), expected=Buffer.from(saved.signature,'utf8')
            if(given.length!==expected.length || !timingSafeEqual(given,expected)) throw new Problem(403,'invalid_recovery_proof')
            return json(200,saved.receipt)
          }
          return json(200,{verified:!!r.used,matchId})
        }
        if (p==='/share/recorded') {
          const r=readData('replay'), last=r.observations.at(-1)
          const gap=String(BigInt(last?.gapMicros??'0')), stamp=new Date(r.endUtc).toISOString()
          res.writeHead(200,{'content-type':'text/html; charset=utf-8','content-security-policy':"default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; frame-ancestors 'none'"})
          const install = process.env.APK_URL
          const installLink = install && /^https:\/\/[a-z0-9./_%?=+:~-]+$/i.test(install) ? '<p><a href="'+install+'">Install Android APK</a></p>' : ''
          return res.end('<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Ghost Wallet · Recorded practice</title><style>body{font:18px system-ui;max-width:34rem;margin:8vh auto;padding:1rem;color:#292d38;background:#faf8f2}a{color:#224dc2}</style><main><p>Ghost Wallet</p><h1>Opening buy vs. waiting for a dip</h1><p>Recorded practice · '+stamp+'</p><p>A bought 20 USDC of SOL at the opening observation. B waited for a 5% dip. The last marked A–B gap was '+(Number(gap)/1e6).toFixed(6)+' USDC.</p><p><a href="https://www.geckoterminal.com">On-chain data provided by GeckoTerminal</a>. Simulated fills use Jupiter quotes.</p>'+installLink+'</main></html>')
        }
        if(/^\/share\/(strategy\/[a-f0-9]{64}|match\/[a-f0-9-]{36})$/.test(p)){
          const [,,kind,id]=p.split('/')
          let hash=id,result=''
          if(kind==='match'){
            const m=store.match(id)
            if(m.manifest.league!=='weekly')throw new Problem(404,'public_match_not_found')
            hash=m.manifest.strategyHash
            const last=m.state.rounds.at(-1)
            result='<p>'+m.status+' · '+new Date(m.manifest.start).toISOString()+'</p>'
            if(last?.gapMicros!=null)result+='<p>Marked A–B gap '+(Number(BigInt(last.gapMicros))/1e6).toFixed(6)+' USDC.</p>'
          }
          const s=store.publicStrategy(hash), [a,b]=s.rules
          const install=process.env.APK_URL
          const link=install && /^https:\/\/[a-z0-9./_%?=+:~-]+$/i.test(install)?'<p><a href="'+install+'">Install Ghost Wallet</a></p>':''
          res.writeHead(200,{'content-type':'text/html; charset=utf-8','content-security-policy':"default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; frame-ancestors 'none'"})
          return res.end('<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Ghost Wallet · Public strategy</title><style>body{font:18px system-ui;max-width:34rem;margin:8vh auto;padding:1rem;color:#262c34;background:#faf8f2}a{color:#224dc2}</style><main><p>Ghost Wallet · Weekly rule league</p><h1>'+a.thresholdBps/100+'% vs '+b.thresholdBps/100+'%</h1><p>Each ghost spends '+Number(BigInt(a.orderMicros))/1e6+' USDC on its first crossing below the opening SOL price.</p>'+result+'<p><a href="/share/strategy/'+hash+'">View strategy</a></p>'+link+'<p><a href="'+ATTRIBUTION.url+'">'+ATTRIBUTION.text+'</a></p></main></html>')
        }
      } else if (req.method==='POST' && (['/v1/challenges','/v1/enrollments','/v1/snapshots','/v1/ai/quote'].includes(p) || /^\/v1\/matches\/[a-f0-9-]{36}\/ai-decisions$/.test(p))) {
        let size=0
        const chunks=[]
        for await (const b of req) {size+=b.length;if(size>8192) throw new Problem(413,'body_too_large');chunks.push(b)}
        let body
        try {body=JSON.parse(Buffer.concat(chunks).toString('utf8'))} catch {throw new Problem(400,'invalid_json')}
        if (!body || typeof body!=='object' || Array.isArray(body)) throw new Problem(400,'object_required')
        if(p.endsWith('/ai-decisions'))return json(201,store.submitChoice(p.split('/')[3],req.headers.authorization,body))
        if(p==='/v1/ai/quote')return json(200,await previewQuote(body))
        if(p==='/v1/snapshots'){
          let balance
          try{balance=await readSnapshot(body.wallet,body.network)}catch(e){if(e instanceof Problem)throw e;throw new Problem(503,'snapshot_rpc_unavailable')}
          return json(201,store.rememberSnapshot(body.wallet,balance))
        }
        return json(201,p==='/v1/challenges'?store.challenge(body):store.enroll(body))
      }
      throw new Problem(404,'not_found')
    } catch(e) {json(e instanceof Problem?e.code:500,{error:e instanceof Problem?e.message:'internal_error'})}
  })
  server.requestTimeout=12000
  server.headersTimeout=10000
  return {server,store,tick}
}
if (process.argv[1] && import.meta.url===pathToFileURL(resolve(process.argv[1])).href) {
  const db=resolve(process.env.GHOST_DB||'.private/ghost.sqlite')
  mkdirSync(dirname(db),{recursive:true})
  const app=service(db,process.env.GHOST_DOMAIN||'ghost-wallet.local',process.env.GHOST_TRUST_LOOPBACK_PROXY==='true')
  const timer=setInterval(()=>app.tick().catch(()=>console.error('Round unavailable; check database and network.')),2000)
  app.server.listen(Number(process.env.PORT||8787),process.env.HOST||'127.0.0.1',()=>console.log('Ghost Wallet server ready on port '+(process.env.PORT||8787)))
  const close=()=>{clearInterval(timer);app.server.close(()=>process.exit(0))}
  process.on('SIGTERM',close);process.on('SIGINT',close)
}
