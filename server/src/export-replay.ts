import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { resolve, dirname } from 'node:path'
import { digest, SOL, USDC } from './market.ts'
import { matchState, runRound } from './engine.ts'

const [capturePath,outPath] = process.argv.slice(2)
if (!capturePath || !outPath) throw Error('Usage: node src/export-replay.ts <private capture.json> <derived replay.json>')
const bytes=readFileSync(capturePath,'utf8'), input=JSON.parse(bytes)
if (input.rounds.length < 2 || !input.rounds.every((r:any)=>r.observation && r.quotes)) throw Error('Incomplete capture')
const s=matchState()
const rules=[{thresholdBps:0,orderMicros:'20000000'},{thresholdBps:500,orderMicros:'20000000'}]
const iso=(n:number) => new Date(n).toISOString()
const observations = input.rounds.map((round:any) => {
  const mark=round.observation
  const quotes=new Map(round.quotes.filter((q:any)=>q.amountIn).map((q:any)=>[q.amountIn,q]))
  const q:any=quotes.get('20000000')
  const id='round-'+round.index
  runRound(s,id,rules,mark,quotes as any,round.evaluatedAt)
  const row=s.rounds.at(-1), [a,b]=row.decisions
  const filled=a.action==='BUY' || b.action==='BUY'
  const available=!!q && q.requestedAt>=mark.receivedAt && q.receivedAt<=round.evaluatedAt && round.evaluatedAt<q.expiresAt && row.status==='marked'
  return {eventId:id,utc:row.utc,observedUtc:row.observedUtc,status:row.status,priceMicros:row.status==='marked'?mark.priceMicros:null,
    actionA:a.action,actionB:b.action,reasonA:a.reason,reasonB:b.reason,
    valueAMicros:row.valueAMicros,valueBMicros:row.valueBMicros,valueHoldMicros:row.valueHoldMicros,gapMicros:row.gapMicros,
    quoteId:filled?q.id:null,amountInMicros:filled?q.amountIn:null,amountOutLamports:filled?q.amountOut:null,
    availableQuote:available?{quoteId:q.id,amountInMicros:q.amountIn,amountOutLamports:q.amountOut,requestedUtc:iso(q.requestedAt),receivedUtc:iso(q.receivedAt),expiresUtc:iso(q.expiresAt),feeBps:q.feeBps,feeMint:q.feeMint,route:q.route}:null,
    evidence: {market:mark.evidence.map((e:any)=>({url:e.url,requestedUtc:iso(e.requestedAt),receivedUtc:iso(e.receivedAt),sha256:e.sha256})),
      quotes:round.quotes.filter((q:any)=>q.evidence).map((q:any)=>({url:q.evidence.url,requestedUtc:iso(q.evidence.requestedAt),receivedUtc:iso(q.evidence.receivedAt),sha256:q.evidence.sha256}))}}
})
const out={schemaVersion:1,id:'opening-'+new Date(input.createdAt).toISOString().replace(/\D/g,'').slice(0,14),mode:'Recorded practice',
  source:'GeckoTerminal pool trades and Jupiter Swap v2 exact-input quotes',sourceUrl:'https://www.geckoterminal.com/solana/pools/'+input.rounds[0].observation.pool,
  attribution:{text:'On-chain data provided by GeckoTerminal',url:'https://www.geckoterminal.com'},quoteSourceUrl:'https://developers.jup.ag/docs/swap',
  startUtc:iso(input.createdAt),endUtc:observations.at(-1).utc,network:'solana-mainnet',inputMint:USDC,outputMint:SOL,
  rules:input.rules,openingBasket:{solLamports:'4000000000',usdcMicros:'400000000'},observations,turningPoint:s.turningPoint,
  ledger:{a:s.a.ledger,b:s.b.ledger},method:'USDC per SOL is computed from the latest qualifying SOL/USDC pool trade; each quote request followed the observation. Buy at opening vs. waiting for a 5% dip. Network fees modeled at zero. Marked portfolio values are micro-USDC, rounded down.',
  captureSha256:digest(bytes),poolOhlcvCheck:input.history??null}
mkdirSync(dirname(resolve(outPath)),{recursive:true})
writeFileSync(outPath,JSON.stringify(out,null,2)+'\n')
console.log('Exported',out.id,'rounds',observations.length,'fills',s.a.ledger.length+s.b.ledger.length,'turning point',s.turningPoint?.eventId)
