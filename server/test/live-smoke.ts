import { generateKeyPairSync, sign } from 'node:crypto'
import { writeFileSync } from 'node:fs'
import { setTimeout as sleep } from 'node:timers/promises'
import { service } from '../src/main.ts'

// A temporary software signer and predetermined test action exercise the public API.
// The test never requests an airdrop, signs a transaction or submits a swap.
const app=service(':memory:')
await new Promise<void>(ok=>app.server.listen(0,'127.0.0.1',ok))
const base='http://127.0.0.1:'+(app.server.address() as any).port
async function api(path:string,body?:any,auth?:string){
  const r=await fetch(base+path,{method:body?'POST':'GET',headers:{'content-type':'application/json',...(auth?{authorization:auth}:{})},body:body?JSON.stringify(body):undefined})
  const out=await r.json()
  if(!r.ok)throw Error(path+' '+r.status+' '+out.error)
  return out
}
const {privateKey,publicKey}=generateKeyPairSync('ed25519')
const bytes=publicKey.export({type:'spki',format:'der'}).subarray(-32)
let wallet='',n=BigInt('0x'+bytes.toString('hex'))
while(n){wallet='123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz'[Number(n%58n)]+wallet;n/=58n}
for(const b of bytes){if(b)break;wallet='1'+wallet}
const evidence:any={runtime:process.version,startUtc:new Date().toISOString(),signing:'Node.js transient Ed25519 test identity',decisionSource:'fixed integration-test BUY',rounds:[]}
const output=process.argv[2]
function save(){if(output)writeFileSync(output,JSON.stringify(evidence,null,2)+'\n')}
const timer=setInterval(()=>app.tick().catch(e=>console.error('Round collector:',e.message)),2000)
try{
  const snap=await api('/v1/snapshots',{wallet,network:'solana-devnet'})
  evidence.emptyDevnetSnapshot={solLamports:snap.solLamports,usdcMicros:snap.usdcMicros,slot:snap.slot,asOf:snap.asOf}
  const c=await api('/v1/challenges',{wallet,thresholdABps:500,thresholdBBps:1000,orderMicros:'20000000',mode:'judge'})
  const r=await api('/v1/enrollments',{id:c.id,signature:sign(null,Buffer.from(c.message,'utf8'),privateKey).toString('base64')})
  evidence.verified=r.verified;evidence.scheduledStartUtc=new Date(c.manifest.start).toISOString();save()
  console.log('Verified; scheduled for',evidence.scheduledStartUtc)
  const path='/v1/matches/'+r.matchId
  let submitted=false
  for(;;){
    if(Date.now()>c.manifest.start+230000)throw Error('Timed out before two fresh live rounds')
    const m=await api(path)
    for(const row of m.state.rounds.slice(evidence.rounds.length)){
      evidence.rounds.push({utc:row.utc,observedUtc:row.observedUtc,status:row.status,actionA:row.decisions[0].action,actionB:row.decisions[1].action,aiAction:row.ai.action,aiReason:row.ai.reason,aiValueMicros:row.ai.valueMicros})
      save();console.log('Round',row.utc,row.status,row.ai.action,row.ai.reason)
    }
    if(submitted && m.state.ai?.ledger.length){
      evidence.aiLedger=m.state.ai.ledger;evidence.result='PASS';evidence.endUtc=new Date().toISOString();save();break
    }
    if(!submitted && Date.now()>=c.manifest.start){
      const ctx=await api(path+'/ai-context')
      if(ctx.status==='ready'){
        const accepted=await api(path+'/ai-decisions',{roundId:ctx.roundId,inputHash:ctx.inputHash,action:'BUY',amountAtoms:'20000000',reason:'Integration test buys the fixed amount in the next valid round.'},'Bearer '+r.aiToken)
        evidence.decision={inputHash:ctx.inputHash,sourceRoundId:ctx.sourceRoundId,targetRoundId:accepted.roundId,cutoff:ctx.cutoff,receivedUtc:new Date().toISOString()}
        submitted=true;save()
      }
    }
    await sleep(1500)
  }
}catch(e){evidence.result='PARTIAL';evidence.error=String(e);save();throw e}
finally{clearInterval(timer);app.server.closeAllConnections();await new Promise<void>(ok=>app.server.close(()=>ok()));app.store.db.close()}
