import test from 'node:test'
import assert from 'node:assert/strict'
import { generateKeyPairSync, sign, verify, createPublicKey } from 'node:crypto'
import { readFileSync, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { book, crossed, ghost, matchState, runRound, value } from '../src/engine.ts'
import { canonical, openStore, publicKeyBytes, seasonStart } from '../src/store.ts'
import { service } from '../src/main.ts'
import { digest, USDC, SOL } from '../src/market.ts'
import { decodeBalances } from '../src/snapshot.ts'

const vectors=JSON.parse(readFileSync(new URL('../data/golden.json',import.meta.url),'utf8'))
const {publicKey,privateKey}=generateKeyPairSync('ed25519')
const bytes=publicKey.export({format:'der',type:'spki'}).subarray(-32)
const alphabet='123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz'
let n=BigInt('0x'+bytes.toString('hex')), wallet=''
while(n>0n){wallet=alphabet[Number(n%58n)]+wallet;n/=58n}
for(const b of bytes){if(b!==0)break; wallet='1'+wallet}
const input={wallet,thresholdABps:500,thresholdBBps:1000,orderMicros:'20000000'}
const signature=(message:string)=>sign(null,Buffer.from(message),privateKey).toString('base64')
const now=Date.UTC(2026,11,5,12,0,5)
const quote=(amountOut='200000000',t=10)=>({id:'q',cluster:'solana-mainnet',amountIn:'20000000',amountOut,inputMint:USDC,outputMint:SOL,requestedAt:t,receivedAt:t+1,expiresAt:t+5000})
const rule=[{thresholdBps:500,orderMicros:'20000000'},{thresholdBps:1000,orderMicros:'20000000'}]
const mark=(priceMicros:string,t:number)=>({priceMicros,status:'fresh',observedAt:t-1,receivedAt:t})

for(const v of vectors.ledger) test('Golden accounting '+v.name,()=>{
  const g=ghost({cash:v.cash,sol:v.sol,locked:v.locked})
  assert.equal(book(g,'event',quote(v.output),10,12,USDC,v.input),'BUY')
  assert.deepEqual(g.basket,{cash:v.cashAfter,sol:v.solAfter,locked:'0'})
  assert.equal(value(g.basket,v.mark),v.valueAfter)
  assert.equal(book(g,'event',quote(v.output),10,12,USDC,v.input),'duplicate')
  assert.equal(g.ledger.length,1)
})
for(const v of vectors.crossings) test('Crossing '+v.bps+' / '+v.previous+' / '+v.price,()=>{
  assert.equal(crossed(v.open,v.previous,v.price,v.bps),v.expected)
})
test('Stale, late, wrong-mint, overdrawn and locked sales preserve ledger',()=>{
  const g=ghost({cash:'10000000',sol:'1',locked:'200000000'})
  const q=quote()
  for(const [bad,t] of [[{...q,expiresAt:12},12],[q,9],[{...q,outputMint:USDC},12],[{...q,cluster:'other'},12],[{...q,amountOut:'0'},12]] as any)
    assert.equal(book(g,'e',bad,10,t,USDC,'20000000'),'unfilled_quote')
  assert.equal(book(g,'e',q,10,12,USDC,'20000000'),'unfilled_balance')
  assert.equal(book(g,'e',{...q,inputMint:SOL,outputMint:USDC},10,12,SOL,'20000000'),'unfilled_balance')
  assert.equal(g.ledger.length,0)
  assert.equal(value(g.basket,null),null)
})
test('Gap fills both on the same quote; duplicate round and lingering below cause no extra fills',()=>{
  const s=matchState()
  for(const [i,p] of ['100000000','89000000','89000000'].entries()){
    const t=100+i*60000,q=quote('200000000',t)
    for(let j=0;j<2;j++)runRound(s,String(i),rule,mark(p,t),new Map([['20000000',q]]),t+2)
  }
  assert.equal(s.rounds.length,3)
  assert.deepEqual([s.a.ledger.length,s.b.ledger.length],[1,1])
  assert.equal(s.a.basket.cash,'380000000')
})
test('Stale mark pauses; missing route never fills on an unchanged price; late-round valuations provisional',()=>{
  const s=matchState()
  runRound(s,'a',rule,mark('100000000',10),new Map(),11)
  runRound(s,'b',rule,mark('95000000',20),new Map(),200000)
  assert.equal(s.rounds[1].valueAMicros,null)
  runRound(s,'c',rule,mark('95000000',200010),new Map(),200011)
  runRound(s,'d',rule,mark('94990000',200020),new Map(),200021)
  assert.equal(s.a.misses,1);assert.equal(s.b.misses,0)
  assert.equal(s.a.ledger.length,0)
})
test('Ed25519 exact UTF8 verification, wrong wallet, expiry, used nonce, strategy hash',()=>{
  const s=openStore(':memory:','ghost-wallet.local')
  try{
    assert.deepEqual(publicKeyBytes(wallet),bytes)
    const c=s.challenge(input,now)
    assert.match(c.message,/Buy 20 USDC once/)
    const p=JSON.parse(c.message.split('\n').at(-1)!)
    assert.equal(p.manifestHash,digest(canonical(c.manifest)))
    assert.throws(()=>s.enroll({id:c.id,signature:signature(c.message+' ')},now),/mismatch/)
    assert.throws(()=>s.enroll({id:c.id,signature:signature(c.message)},c.expiresAt),/expired/)
    const receipt=s.enroll({id:c.id,signature:signature(c.message)},now)
    assert.equal(receipt.verified,true)
    assert.equal(receipt.commitment,p.manifestHash)
    assert.throws(()=>s.enroll({id:c.id,signature:signature(c.message)},now),/already_used/)
    assert.equal(s.match(receipt.matchId,now).status,'scheduled')
    assert.ok(!JSON.stringify(s.match(receipt.matchId,now)).includes(wallet))
    assert.throws(()=>s.challenge({...input,orderMicros:'999999999'},now),/supported_orders/)
    assert.throws(()=>s.challenge({...input,sourceStrategyVersion:'private'},now),/unknown_public_strategy/)
    assert.throws(()=>s.challenge({...input,mode:'replay'},now),/unknown_mode/)
    assert.throws(()=>s.challenge({...input,wallet:'not-a-wallet'},now),/invalid_wallet/)
  }finally{s.db.close()}
})
test('Common weekly clock, persisted rounds, ties remain provisional after outages; private and replay cannot rank',()=>{
  const dir=mkdtempSync(join(tmpdir(),'ghost-wallet-test-')),file=join(dir,'s.db')
  let s=openStore(file,'ghost-wallet.local')
  try{
    const c=s.challenge({...input,mode:'weekly'},now)
    const {start}=c.manifest;assert.equal(start,seasonStart(now))
    const receipt=s.enroll({id:c.id,signature:signature(c.message)},now)
    const privateC=s.challenge(input,now)
    s.enroll({id:privateC.id,signature:signature(privateC.message)},now)
    s.append(start,mark('100000000',start),new Map(),start+2)
    s.db.close();s=openStore(file,'ghost-wallet.local')
    s.append(start,mark('90000000',start),new Map(),start+3)
    assert.equal(s.match(receipt.matchId,start).state.rounds.length,1)
    const standings=s.league(start,start+604800001)
    assert.equal(standings.rows.length,2);assert.equal(standings.rows[0].rank,null)
    assert.equal(s.challenge({...input,sourceStrategyVersion:c.strategyHash},now).manifest.sourceStrategyVersion,c.strategyHash)
  }finally{s.db.close();rmSync(dir,{recursive:true,force:true})}
})
test('Offline verifiable public signing vector',()=>{
  const v=JSON.parse(readFileSync(new URL('../data/signature-vector.json',import.meta.url),'utf8'))
  const key=createPublicKey({key:Buffer.concat([Buffer.from('302a300506032b6570032100','hex'),publicKeyBytes(v.wallet)]),format:'der',type:'spki'})
  assert.equal(digest(canonical(v.manifest)),v.commitment)
  assert.equal(verify(null,Buffer.from(v.message),key,Buffer.from(v.signature,'base64')),true)
})
test('Weekly final ties rank together only with terminal liquidation evidence',()=>{
  const s=openStore(':memory:','ghost-wallet.local')
  try{
    const c=s.challenge({...input,mode:'weekly'},now)
    s.enroll({id:c.id,signature:signature(c.message)},now)
    const start=c.manifest.start,end=c.manifest.end
    const st=matchState();st.firstValue='800000000'
    st.rounds=Array.from({length:10080},(_,i)=>({eventId:String(start+i*60000),status:'marked',valueAMicros:'800000000',valueBMicros:'800000000'}))
    s.db.prepare('UPDATE match SET state=? WHERE id=?').run(JSON.stringify(st),c.manifest.matchId)
    assert.deepEqual(s.league(start,end).rows.map(r=>r.rank),[null,null])
    s.db.prepare('INSERT INTO liquidation VALUES(?,?,?)').run(start,st.a.basket.sol,JSON.stringify({amountOut:'399000000'}))
    const rows=s.league(start,end).rows
    assert.deepEqual(rows.map(r=>r.rank),[1,1])
    assert.equal(rows[0].liquidationMicros,'799000000')
  }finally{s.db.close()}
})
test('Read-only snapshot includes wrapped SOL once, excludes unsupported tokens, pins slot and owner',()=>{
  const program='TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA'
  const entry=(mint:string,amount:string,decimals:number)=>({account:{owner:program,data:{parsed:{info:{owner:wallet,state:'initialized',mint,tokenAmount:{amount,decimals}}}}}})
  const r=(value:any,slot=10)=>({value,context:{slot}})
  const rows=[r('9007199254740993'),r([entry(SOL,'7',9),entry(USDC,'10000000',6),entry('unknown','10',2)]),r([])]
  const snap=decodeBalances(wallet,'solana-mainnet',rows)
  assert.equal(snap.solLamports,'9007199254741000');assert.equal(snap.usdcMicros,'10000000');assert.equal(snap.excludedCount,1)
  assert.throws(()=>decodeBalances(wallet,'solana-mainnet',[rows[0],r([],11),rows[2]]),/slot_mismatch/)
  const s=openStore(':memory:','ghost-wallet.local')
  try{
    const saved=s.rememberSnapshot(wallet,{...snap,asOf:now},now)
    const c=s.challenge({...input,sourceSnapshotId:saved.id},now)
    assert.equal(c.manifest.basket.sol,snap.solLamports)
    s.enroll({id:c.id,signature:signature(c.message)},now)
    assert.equal(s.match(c.manifest.matchId).state.b.basket.sol,snap.solLamports)
    assert.throws(()=>s.challenge({...input,mode:'weekly',sourceSnapshotId:saved.id},now),/common_basket/)
    assert.throws(()=>s.challenge({...input,sourceSnapshotId:saved.id},now+86400001),/snapshot_unavailable/)
  }finally{s.db.close()}
})
test('AI player is authorized, bounded and next-round only. Repeated choices cannot rewrite history.',()=>{
  const s=openStore(':memory:','ghost-wallet.local')
  try{
    const c=s.challenge({...input,mode:'judge'},now), receipt=s.enroll({id:c.id,signature:signature(c.message)},now)
    const start=c.manifest.start, id=receipt.matchId, token='Bearer '+receipt.aiToken
    assert.equal(s.aiContext(id,start).status,'awaiting_round')
    s.append(start,mark('100000000',start),new Map(),start+10)
    const ctx=s.aiContext(id,start+20)
    assert.equal(ctx.status,'ready')
    assert.ok('roundId' in ctx)
    const buy={action:'BUY',amountAtoms:'20000000',roundId:ctx.roundId,inputHash:ctx.inputHash,reason:'Buy a fixed amount.'}
    assert.throws(()=>s.submitChoice(id,'wrong',buy,start+30),/token/)
    assert.throws(()=>s.submitChoice(id,token,{...buy,amountAtoms:'100'},start+30),/amount/)
    assert.throws(()=>s.submitChoice(id,token,{...buy,action:'SEND'},start+30),/action/)
    assert.throws(()=>s.submitChoice(id,token,buy,ctx.roundId!),/context/)
    assert.deepEqual(s.submitChoice(id,token,buy,start+30),s.submitChoice(id,token,buy,start+31))
    assert.throws(()=>s.submitChoice(id,token,{...buy,reason:'different'},start+40),/locked/)
    const t=Number(ctx.roundId)
    s.append(t,mark('95000000',t),new Map([['20000000',quote('210000000',t)]]),t+2)
    const state=s.match(id,t+3).state
    assert.equal(state.ai.ledger.length,1)
    assert.equal(state.rounds.at(-1).ai.action,'BUY')
    assert.equal(state.rounds[0].ai.reason,'no_decision_before_deadline')
    assert.equal(state.rounds.at(-1).ai.submitted.context.availableUsdcMicros,'400000000')
    assert.ok(!JSON.stringify(s.match(id)).includes(receipt.aiToken!))
  }finally{s.db.close()}
})
test('Recorded match is recomputable from the displayed qualified quote and atomic initial holdings',()=>{
  const r=JSON.parse(readFileSync(new URL('../data/replay.json',import.meta.url),'utf8'))
  const state=matchState()
  for(const row of r.observations){
    const q=row.availableQuote
    const now=Date.parse(row.utc), t=Date.parse(q.requestedUtc)
    const actual={...quote(q.amountOutLamports,t),id:q.quoteId,receivedAt:Date.parse(q.receivedUtc),expiresAt:Date.parse(q.expiresUtc)}
    const m={priceMicros:row.priceMicros,status:'fresh',observedAt:Date.parse(row.observedUtc),receivedAt:t}
    runRound(state,row.eventId,[{thresholdBps:0,orderMicros:'20000000'},rule[0]],m,new Map([['20000000',actual]]),now)
    const event=state.rounds.at(-1)
    assert.deepEqual([event.valueAMicros,event.valueBMicros,event.gapMicros],[row.valueAMicros,row.valueBMicros,row.gapMicros])
  }
  assert.deepEqual(state.turningPoint,r.turningPoint)
})
test('HTTP enrollment round-trip, private receipt recovery, real replay & unknown route',async()=>{
  const app=service(':memory:')
  await new Promise<void>(ok=>app.server.listen(0,'127.0.0.1',ok))
  const root='http://127.0.0.1:'+(app.server.address() as any).port
  async function post(path:string,body:any){let r=await fetch(root+path,{method:'POST',body:JSON.stringify(body)});assert.equal(r.status,201);return r.json()}
  try{
    assert.equal((await (await fetch(root+'/v1/health')).json()).ok,true)
    const c=await post('/v1/challenges',input)
    const r=await post('/v1/enrollments',{id:c.id,signature:signature(c.message)})
    assert.equal((await (await fetch(root+'/v1/matches/'+r.matchId)).json()).verified,true)
    assert.equal((await (await fetch(root+'/v1/enrollments/'+c.id)).json()).matchId,r.matchId)
    assert.equal((await (await fetch(root+'/v1/enrollments/'+c.id)).json()).aiToken,undefined)
    assert.equal((await (await fetch(root+'/v1/enrollments/'+c.id,{headers:{Authorization:'Signature '+signature(c.message)}})).json()).aiToken,r.aiToken)
    const replay=await (await fetch(root+'/v1/replays')).json()
    assert.ok(replay[0].id)
    assert.equal((await (await fetch(root+'/v1/replays/'+replay[0].id)).json()).mode,'Recorded practice')
    assert.equal((await fetch(root+'/share/recorded')).status,200)
    assert.equal((await fetch(root+'/share/match/'+r.matchId)).status,404)
    assert.equal((await fetch(root+'/v1/ai/quote',{method:'POST',body:JSON.stringify({action:'SELL',amountAtoms:'20000000'})})).status,400)
    const wc=await post('/v1/challenges',{...input,mode:'weekly'})
    const wr=await post('/v1/enrollments',{id:wc.id,signature:signature(wc.message)})
    assert.equal((await (await fetch(root+'/v1/strategies/'+wc.strategyHash)).json()).strategyHash,wc.strategyHash)
    assert.equal((await fetch(root+'/share/match/'+wr.matchId)).status,200)
    assert.equal((await fetch(root+'/share/strategy/'+wc.strategyHash)).status,200)
    assert.equal((await fetch(root+'/unknown')).status,404)
  }finally{app.server.closeAllConnections();await new Promise<void>(ok=>app.server.close(()=>ok()));app.store.db.close()}
})
