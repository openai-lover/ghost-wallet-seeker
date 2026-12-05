import { DatabaseSync } from 'node:sqlite'
import { createPublicKey, randomBytes, randomUUID, verify } from 'node:crypto'
import { digest, SOL, USDC } from './market.ts'
import { matchState, opening, runRound } from './engine.ts'
import type { Mark, Quote } from './engine.ts'
import { playerContext, choose, executePlayer } from './player.ts'

const alphabet = '123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz'
export function publicKeyBytes(s: string) {
  if (typeof s !== 'string' || !/^[1-9A-HJ-NP-Za-km-z]{32,44}$/.test(s)) throw new Problem(400,'invalid_wallet')
  let n = 0n
  for (const c of s) n = n * 58n + BigInt(alphabet.indexOf(c))
  const bytes = []
  while (n) { bytes.unshift(Number(n % 256n)); n /= 256n }
  const b = Buffer.concat([Buffer.alloc(s.match(/^1*/)?.[0].length ?? 0), Buffer.from(bytes)])
  if (b.length !== 32) throw new Problem(400,'invalid_wallet')
  return b
}
export class Problem extends Error {
  code: number
  constructor(code: number, message: string) { super(message); this.code = code }
}
export function canonical(v: any): string {
  if (Array.isArray(v)) return '[' + v.map(canonical).join(',') + ']'
  if (v && typeof v === 'object') return '{' + Object.keys(v).sort().map(k => JSON.stringify(k) + ':' + canonical(v[k])).join(',') + '}'
  if (v === null || typeof v === 'string' || typeof v === 'boolean' || Number.isSafeInteger(v)) return JSON.stringify(v)
  throw Error('unsupported_canonical_value')
}
const week = 604800000
export function seasonStart(now: number) {
  const monday = Date.UTC(1970,0,5)
  return monday + (Math.floor((now - monday) / week) + 1) * week
}
export function openStore(file: string, domain: string) {
  const db = new DatabaseSync(file, { timeout: 5000 })
  db.exec(`PRAGMA journal_mode=WAL; PRAGMA foreign_keys=ON;
    CREATE TABLE IF NOT EXISTS challenge(id TEXT PRIMARY KEY, data TEXT NOT NULL, expiry INTEGER NOT NULL, used INTEGER NOT NULL DEFAULT 0);
    CREATE TABLE IF NOT EXISTS snapshot(id TEXT PRIMARY KEY, owner TEXT NOT NULL, data TEXT NOT NULL, created INTEGER NOT NULL);
    CREATE TABLE IF NOT EXISTS match(id TEXT PRIMARY KEY, start INTEGER NOT NULL, end INTEGER NOT NULL, league TEXT NOT NULL, manifest TEXT NOT NULL, state TEXT NOT NULL, verified TEXT NOT NULL);
    CREATE TABLE IF NOT EXISTS ticks(id INTEGER PRIMARY KEY, body TEXT NOT NULL);
    CREATE TABLE IF NOT EXISTS processed(match_id TEXT NOT NULL, tick INTEGER NOT NULL, PRIMARY KEY(match_id,tick));
    CREATE TABLE IF NOT EXISTS ai_choice(match_id TEXT NOT NULL,tick INTEGER NOT NULL,body TEXT NOT NULL,PRIMARY KEY(match_id,tick));
    CREATE TABLE IF NOT EXISTS liquidation(season INTEGER NOT NULL,amount TEXT NOT NULL,quote TEXT,PRIMARY KEY(season,amount));
    CREATE INDEX IF NOT EXISTS match_clock ON match(start,end);
    CREATE INDEX IF NOT EXISTS challenge_expiry ON challenge(expiry);`)
  function tx<T>(f: () => T) {
    db.exec('BEGIN IMMEDIATE')
    try { const out = f(); db.exec('COMMIT'); return out } catch(e) { db.exec('ROLLBACK'); throw e }
  }
  function rememberSnapshot(wallet:string, balance:any, now=Date.now()) {
    const id=randomUUID()
    db.prepare('DELETE FROM snapshot WHERE created<?').run(now-86400000)
    db.prepare('INSERT INTO snapshot VALUES(?,?,?,?)').run(id,digest(wallet),JSON.stringify(balance),now)
    return {id,...balance}
  }
  function challenge(body: any, now = Date.now()) {
    publicKeyBytes(body.wallet)
    const thresholds = [body.thresholdABps, body.thresholdBBps]
    if (!thresholds.every(n => Number.isInteger(n) && n >= 1 && n <= 9999) || thresholds[0] === thresholds[1]) throw new Problem(400,'invalid_thresholds')
    if (typeof body.orderMicros !== 'string' || !['10000000','20000000','40000000'].includes(body.orderMicros)) throw new Problem(400,'supported_orders_are_10_20_40_USDC')
    const mode = body.mode ?? 'personal'
    if (!['personal','weekly','judge'].includes(mode)) throw new Problem(400,'unknown_mode')
    const source = body.sourceStrategyVersion ?? null
    if (source !== null && (typeof source !== 'string' || source.length > 64 || !db.prepare("SELECT 1 FROM match WHERE league='weekly' AND json_extract(manifest,'$.strategyHash')=?").get(source))) throw new Problem(400,'unknown_public_strategy')
    const rules = thresholds.map(thresholdBps => ({ thresholdBps, orderMicros: body.orderMicros, maxExecutions: 1, maxSpendMicros: body.orderMicros,
      reference: 'match_open', triggerMode: 'first_crossing', direction: 'BUY', inputMint: USDC, outputMint: SOL, network: 'solana-mainnet' }))
    const strategyHash = digest(canonical({schemaVersion:1,sourceStrategyVersion:source,rules}))
    const start = mode === 'weekly' ? seasonStart(now) : Math.ceil((now + 60000)/60000)*60000
    let snapshot:any = { ...opening, kind: 'simulation-practice-basket' }
    if (body.sourceSnapshotId!=null) {
      if (mode==='weekly') throw new Problem(400,'weekly_requires_common_basket')
      if(typeof body.sourceSnapshotId!=='string') throw new Problem(400,'invalid_snapshot')
      const r=db.prepare('SELECT data FROM snapshot WHERE id=? AND owner=? AND created>=?').get(body.sourceSnapshotId,digest(body.wallet),now-86400000) as any
      if(!r) throw new Problem(404,'snapshot_unavailable')
      const selected=JSON.parse(r.data)
      snapshot={kind:'wallet-simulation-copy',sol:selected.solLamports,cash:selected.usdcMicros,locked:'0',id:body.sourceSnapshotId,slot:selected.slot,asOf:selected.asOf,network:selected.network}
    }
    const manifest = { schemaVersion: 1, domain, environment: 'development', network: 'solana-devnet', marketNetwork:'solana-mainnet',
      matchId: randomUUID(), league: mode, season: mode === 'weekly' ? new Date(start).toISOString() : 'private',
      start, end: start + (mode === 'judge' ? 600000 : week), orderPolicy:'SOL-USDC-v1/first-fresh-round/one-attempt/quote-output-net/zero-chain-fees',
      roundIntervalMs:60000, basket: snapshot, snapshotHash: digest(canonical(snapshot)), rules, sourceStrategyVersion: source, strategyHash }
    const id = randomUUID(), expiresAt = Math.min(start, now+180000)
    const payload = {domain,environment:manifest.environment,network:manifest.network,league:mode,season:manifest.season,matchId:manifest.matchId,start,
      snapshotHash:manifest.snapshotHash,strategyHash,rulesVersion:manifest.orderPolicy,manifestHash:digest(canonical(manifest)),wallet:body.wallet,nonce:randomBytes(24).toString('hex'),expiresAt}
    const message = 'GHOST WALLET • Simulation enrollment\n' +
      (snapshot.kind==='simulation-practice-basket'?'Practice basket: 4 SOL + 400 USDC.':('Wallet copy at '+snapshot.network+' slot '+snapshot.slot+': '+snapshot.sol+' SOL lamports, '+snapshot.cash+' USDC millionths.')) + ' No funds move.\n' +
      'Buy ' + (BigInt(body.orderMicros)/1000000n) + ' USDC once at drops of ' + (thresholds[0]/100) + '% and ' + (thresholds[1]/100) + '%.\n' + canonical(payload)
    const data = {id,message,expiresAt,manifest,strategyHash}
    db.prepare('DELETE FROM challenge WHERE expiry < ?').run(now - 86400000)
    db.prepare('INSERT INTO challenge(id,data,expiry) VALUES(?,?,?)').run(id,JSON.stringify(data),expiresAt)
    return data
  }
  function enroll(body: any, now = Date.now()) {
    if (typeof body.id !== 'string' || typeof body.signature !== 'string' || !/^[A-Za-z0-9+/]{86}==$/.test(body.signature)) throw new Problem(400,'invalid_signature_encoding')
    return tx(() => {
      const row = db.prepare('SELECT * FROM challenge WHERE id=?').get(body.id) as any
      if (!row) throw new Problem(404,'unknown_challenge')
      if (row.used) throw new Problem(409,'nonce_already_used')
      if (now >= row.expiry) throw new Problem(410,'challenge_expired')
      const c = JSON.parse(row.data), manifest = c.manifest
      const p = JSON.parse(c.message.split('\n').at(-1))
      if (p.domain !== domain || p.manifestHash !== digest(canonical(manifest)) || manifest.start <= now || (manifest.league === 'weekly' && seasonStart(now) !== manifest.start)) throw new Problem(409,'season_or_manifest_changed')
      const key = createPublicKey({key:Buffer.concat([Buffer.from('302a300506032b6570032100','hex'),publicKeyBytes(p.wallet)]),format:'der',type:'spki'})
      if (!verify(null,Buffer.from(c.message,'utf8'),key,Buffer.from(body.signature,'base64'))) throw new Problem(403,'signature_mismatch')
      const receipt = { matchId: manifest.matchId, verified: true, signer:p.wallet, commitment:p.manifestHash, verifiedAt:now,aiToken:manifest.league==='weekly'?null:randomBytes(32).toString('hex') }
      db.prepare('UPDATE challenge SET used=1 WHERE id=?').run(body.id)
      const {cash,sol,locked}=manifest.basket
      db.prepare('INSERT INTO match VALUES(?,?,?,?,?,?,?)').run(manifest.matchId,manifest.start,manifest.end,manifest.league,JSON.stringify(manifest),JSON.stringify(matchState({cash,sol,locked})),JSON.stringify({receipt,signature:body.signature,message:c.message}))
      return receipt
    })
  }
  function active(tick: number) {
    return db.prepare('SELECT id,manifest FROM match WHERE start<=? AND end>? ORDER BY id').all(tick,tick) as {id:string, manifest:string}[]
  }
  function append(tick: number, mark: Mark, quotes: Map<string,Quote>, evaluatedAt: number) {
    return tx(() => {
      // The first writer establishes the shared round; every entrant uses those identical inputs.
      db.prepare('INSERT OR IGNORE INTO ticks VALUES(?,?)').run(tick,JSON.stringify({mark,quotes:[...quotes],evaluatedAt}))
      const saved = JSON.parse((db.prepare('SELECT body FROM ticks WHERE id=?').get(tick) as any).body)
      for (const {id,manifest} of active(tick)) {
        if (!db.prepare('INSERT OR IGNORE INTO processed VALUES(?,?)').run(id,tick).changes) continue
        const state = JSON.parse((db.prepare('SELECT state FROM match WHERE id=?').get(id) as any).state)
        runRound(state,String(tick),JSON.parse(manifest).rules,saved.mark,new Map(saved.quotes),saved.evaluatedAt)
        const choice=db.prepare('SELECT body FROM ai_choice WHERE match_id=? AND tick=?').get(id,tick) as any
        const record=choice?JSON.parse(choice.body):null
        executePlayer(state,JSON.parse(manifest),tick,saved.mark,new Map(saved.quotes),saved.evaluatedAt,record?{...record.choice,receivedAt:record.receivedAt,context:record.context}:null)
        db.prepare('UPDATE match SET state=? WHERE id=?').run(JSON.stringify(state),id)
      }
    })
  }
  function match(id: string, now=Date.now()) {
    const r = db.prepare('SELECT manifest,state FROM match WHERE id=?').get(id) as any
    if (!r) throw new Problem(404,'match_not_found')
    const m = JSON.parse(r.manifest), s=JSON.parse(r.state)
    return { matchId:id, verified:true, status:now<m.start?'scheduled':now<m.end?'live':'ended', manifest:m, state:s, serverTime:now }
  }
  function publicStrategy(hash:string){
    const row=db.prepare("SELECT manifest FROM match WHERE league='weekly' AND json_extract(manifest,'$.strategyHash')=? LIMIT 1").get(hash)
    if(!row) throw new Problem(404,'public_strategy_not_found')
    const m=JSON.parse(String(row.manifest))
    return {strategyHash:m.strategyHash,sourceStrategyVersion:m.sourceStrategyVersion,schemaVersion:1,rules:m.rules}
  }
  function aiContext(id:string,now=Date.now()){
    const m=match(id,now)
    return playerContext(m.state,m.manifest,now)
  }
  function submitChoice(id:string,token:string|undefined,body:any,now=Date.now()){
    return tx(()=>{
      const m=db.prepare('SELECT verified FROM match WHERE id=?').get(id) as any
      const expected=m && JSON.parse(m.verified).receipt.aiToken
      if(!expected || token!=='Bearer '+expected) throw new Problem(403,'invalid_player_token')
      const ctx=aiContext(id,now),choice=choose(ctx,body)
      const previous=db.prepare('SELECT body FROM ai_choice WHERE match_id=? AND tick=?').get(id,choice.roundId) as any
      if(previous){
        const old=JSON.parse(previous.body)
        if(canonical(old.choice)!==canonical(choice)) throw new Problem(409,'decision_already_locked')
      }else{
        db.prepare('INSERT INTO ai_choice VALUES(?,?,?)').run(id,choice.roundId,JSON.stringify({choice,receivedAt:now,context:ctx}))
      }
      return {status:'queued',roundId:choice.roundId}
    })
  }
  function league(start: number, now=Date.now()) {
    const rows: any[] = []
    for (const r of db.prepare("SELECT id,manifest,state FROM match WHERE league='weekly' AND start=?").all(start) as any[]) {
      const s=JSON.parse(r.state), m=JSON.parse(r.manifest), last=s.rounds.at(-1)
      const completed = now >= m.end && s.rounds.length === week / 60000 && s.rounds.every((v:any)=>v.status==='marked')
      for (const [idx,g] of [s.a,s.b].entries()) {
        const total=idx?last?.valueBMicros:last?.valueAMicros
        const amount=g.basket.sol
        const liq=db.prepare('SELECT quote FROM liquidation WHERE season=? AND amount=?').get(start,amount)
        const estimate=amount==='0'?g.basket.cash:(liq?.quote?String(BigInt(g.basket.cash)+BigInt(JSON.parse(String(liq.quote)).amountOut)):null)
        rows.push({matchId:r.id,ghost:idx?'B':'A',strategyHash:m.strategyHash,rules:m.rules,markedMicros:total??null,
          pnlMicros:total != null && s.firstValue != null ? String(BigInt(total)-BigInt(s.firstValue)) : null,
          initialMicros:s.firstValue,drawdownPpm:g.maxDrawdownPpm,unfilled:g.misses,liquidationMicros:estimate,
          valuationStatus:completed && estimate!==null?'final-mark':'provisional',rank:null})
      }
    }
    const finals=rows.filter(r=>r.valuationStatus==='final-mark' && r.pnlMicros!==null)
    function cmp(a:any,b:any) {
      const delta=BigInt(b.pnlMicros)*BigInt(a.initialMicros) - BigInt(a.pnlMicros)*BigInt(b.initialMicros)
      return delta>0n?1:delta<0n?-1:a.drawdownPpm-b.drawdownPpm
    }
    finals.sort(cmp)
    finals.forEach((r,i)=>r.rank=i>0 && !cmp(r,finals[i-1])?finals[i-1].rank:i+1)
    return { mode:'weekly-live-rule-ghosts',start,end:start+week,serverTime:now,rows:[...finals,...rows.filter(r=>r.rank===null)],feeModel:'Net Jupiter quote output; zero simulated chain fees',valuation:'Pool trade mark in USDC; independent size-specific terminal liquidation quote required for final ranking' }
  }
  return { db, rememberSnapshot, challenge, enroll, active, append, match, league, aiContext, submitChoice, publicStrategy }
}
