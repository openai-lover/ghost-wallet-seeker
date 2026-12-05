import { SOL, USDC } from './market.ts'
import { Problem, publicKeyBytes } from './store.ts'

const TOKEN='TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA'
const TOKEN_2022='TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb'
const DEV_USDC='4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU'
export function decodeBalances(wallet:string, network:string, results:any[]) {
  const [native,classic,token2022]=results
  if (!native || !classic || !token2022 || results.some(r=>r.context?.slot!==native.context?.slot) || !Number.isSafeInteger(native.context?.slot)) throw new Problem(503,'retry_finalized_slot_mismatch')
  if (typeof native.value!=='string' || !/^\d{1,20}$/.test(native.value)) throw new Problem(503,'invalid_native_balance')
  let sol=BigInt(native.value), usdc=0n
  const excluded=new Set<string>()
  const usdcMint=network==='solana-devnet'?DEV_USDC:USDC
  for (const [program,accounts] of [[TOKEN,classic.value],[TOKEN_2022,token2022.value]] as const) {
    if (!Array.isArray(accounts)) throw new Problem(503,'invalid_token_accounts')
    for(const record of accounts) {
      const info=record.account?.data?.parsed?.info
      if(!info || info.owner!==wallet || record.account.owner!==program || !/^\d{1,20}$/.test(info.tokenAmount?.amount)) throw new Problem(503,'invalid_token_account')
      const amount=BigInt(info.tokenAmount.amount)
      if (amount===0n) continue
      if (program===TOKEN && info.state==='initialized' && info.mint===SOL && info.tokenAmount.decimals===9) sol+=amount
      else if (program===TOKEN && info.state==='initialized' && info.mint===usdcMint && info.tokenAmount.decimals===6) usdc+=amount
      else excluded.add(info.mint)
    }
  }
  return {network,solLamports:String(sol),usdcMicros:String(usdc),excludedCount:excluded.size,slot:native.context.slot,
    usdcMint,wrappedSolMint:SOL,excludedScope:'Unpriced, frozen, and Token-2022 balances excluded; stake accounts excluded.'}
}
export async function readSnapshot(wallet:string,network:string) {
  publicKeyBytes(wallet)
  if(!['solana-mainnet','solana-devnet'].includes(network)) throw new Problem(400,'unknown_snapshot_network')
  const rpc=network==='solana-devnet'?(process.env.DEVNET_RPC||'https://api.devnet.solana.com'):(process.env.MAINNET_RPC||'https://api.mainnet-beta.solana.com')
  const cfg={commitment:'finalized',encoding:'jsonParsed'}
  const calls=[['getBalance',[wallet,{commitment:'finalized'}]],['getTokenAccountsByOwner',[wallet,{programId:TOKEN},cfg]],['getTokenAccountsByOwner',[wallet,{programId:TOKEN_2022},cfg]]]
  for(let attempt=0;attempt<2;attempt++){
    const requestedAt=Date.now()
    const results=await Promise.all(calls.map(async ([method,params],id)=>{
      const response=await fetch(rpc,{method:'POST',headers:{'content-type':'application/json'},signal:AbortSignal.timeout(9000),body:JSON.stringify({jsonrpc:'2.0',method,params,id})})
      if(!response.ok) throw new Problem(503,'snapshot_rpc_http_'+response.status)
      // Preserve unsigned 64-bit lamports in the original JSON lexeme before any double conversion.
      const parsed=JSON.parse(await response.text(), (key:string,value:unknown,context?:{source:string}) => {
        if(key==='value' && typeof value==='number'){
          if(!context?.source) throw new Problem(503,'integer_source_unavailable')
          return context.source
        }
        return value
      })
      if(!parsed.result) throw new Problem(503,'snapshot_rpc_unavailable')
      return parsed.result
    }))
    try{return {...decodeBalances(wallet,network,results),requestedAt,asOf:Date.now()}}
    catch(e){if(!(e instanceof Problem) || e.message!=='retry_finalized_slot_mismatch' || attempt>0) throw e}
  }
  throw new Problem(503,'snapshot_rpc_unavailable')
}
