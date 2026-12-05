import { mkdirSync, writeFileSync } from 'node:fs'
import { resolve, join } from 'node:path'
import { setTimeout as sleep } from 'node:timers/promises'
import { market, quote, USDC, poolHistory } from './market.ts'

// Keep provider payload-derived snapshots on the operator machine. Publish only the derived match.
const destination = resolve(process.argv[2] ?? '.private/capture')
mkdirSync(destination, { recursive: true })
const rules = { a: 'Buy exactly 20 USDC of SOL at the first fresh observed round', b: 'Buy exactly 20 USDC once at 5% below match open', baseline: 'Hold', feeModel: 'Jupiter net output; zero simulated chain fees' }
const session: any = { createdAt: Date.now(), rules, rounds: [] }
const save = () => writeFileSync(join(destination, 'capture.json'), JSON.stringify(session, null, 2))
save()
for (let index = 0; index < 4; index++) {
  try {
    const observation = await market(true)
    const result = await Promise.allSettled(['20000000','40000000'].map(amount => quote(USDC, amount)))
    const quotes = result.map((q) => q.status === 'fulfilled' ? q.value : { failure: String(q.reason) })
    session.rounds.push({ index, observation, quotes, evaluatedAt: Date.now() })
    console.log('Round', index, observation.status, new Date(observation.observedAt ?? 0).toISOString(), 'quotes', quotes.map(q => 'id' in q ? 'available' : 'failed'))
    if (!session.history) {
      try {
        const history = await poolHistory(observation.pool, Math.floor(session.createdAt / 1000) - 3600)
        session.history = { evidence: history.evidence, rowCount: history.rows.length }
      } catch (error) { session.historyError = String(error) }
    }
  } catch (error) {
    session.rounds.push({ index, error: String(error), evaluatedAt: Date.now() })
    console.log('Observation unavailable', String(error), (error as any).cause?.code ?? '')
  }
  save()
  if (index < 3) await sleep(61000)
}
