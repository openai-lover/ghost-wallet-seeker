import { book, ghost, validMark, valuation } from './engine.ts'
import type { Mark, Quote } from './engine.ts'
import { digest, SOL, USDC } from './market.ts'
import { canonical, Problem } from './store.ts'

export const AI_AMOUNTS={BUY:'20000000',SELL:'100000000',HOLD:'0'} as const
export function playerContext(state:any,manifest:any,now:number){
  if(manifest.league==='weekly') throw new Problem(400,'weekly_rules_only')
  if(now>=manifest.end) return {status:'ended'} as const
  const last=state.rounds.at(-1), bucket=Math.floor(now/60000)*60000, roundId=bucket+60000
  if(!last || Number(last.eventId)!==bucket || !state.ai || last.status!=='marked' || roundId>=manifest.end) return {status:'awaiting_round'} as const
  const input={matchId:manifest.matchId,roundId,deadline:roundId,sourceRoundId:bucket,cutoff:Date.parse(last.utc),observedAt:Date.parse(last.observedUtc),openMicros:state.open,priceMicros:state.previous,availableUsdcMicros:state.ai.basket.cash,
    availableSolLamports:state.ai.basket.sol,allowed:['BUY','SELL','HOLD'],amounts:AI_AMOUNTS,network:'solana-mainnet',baseMint:SOL,quoteMint:USDC}
  return {status:'ready',...input,inputHash:digest(canonical(input))} as const
}
export function choose(ctx:any,body:any){
  if(ctx.status!=='ready'||body.roundId!==ctx.roundId||body.inputHash!==ctx.inputHash) throw new Problem(409,'late_or_stale_context')
  if(!Object.hasOwn(AI_AMOUNTS,body.action) || typeof body.reason!=='string' || !body.reason.trim() || body.reason.length>300) throw new Problem(400,'invalid_action_or_reason')
  const action=body.action as keyof typeof AI_AMOUNTS
  if(body.amountAtoms!==AI_AMOUNTS[action]) throw new Problem(400,'invalid_model_amount')
  if((action==='BUY' && BigInt(ctx.availableUsdcMicros)<BigInt(body.amountAtoms)) || (action==='SELL' && BigInt(ctx.availableSolLamports)<BigInt(body.amountAtoms))) throw new Problem(400,'insufficient_available_balance')
  return {inputHash:ctx.inputHash,roundId:ctx.roundId,action,amountAtoms:body.amountAtoms,reason:body.reason.trim()}
}
export function executePlayer(state:any,manifest:any,tick:number,mark:Mark,quotes:Map<string,Quote>,now:number,choice:any){
  if(manifest.league==='weekly') return
  state.ai??=ghost({cash:manifest.basket.cash,sol:manifest.basket.sol,locked:'0'})
  const g=state.ai, fresh=validMark(mark,now)
  let action='HOLD',reason=choice?.reason??'no_decision_before_deadline'
  if(choice?.action && choice.action!=='HOLD'){
    const mint=choice.action==='BUY'?USDC:SOL
    const q=quotes.get(choice.amountAtoms)
    const result=fresh && q ? book(g,tick+'/AI',q,mark.receivedAt,now,mint,choice.amountAtoms) : (fresh?'no_route':'stale_market')
    if(result===choice.action) action=result
    else {g.misses++;reason=result}
  }
  state.rounds.at(-1).ai={action,reason,submitted:choice??null,valueMicros:valuation(g,fresh?mark.priceMicros:null)}
}
