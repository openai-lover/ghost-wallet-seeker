import { SOL, USDC } from './market.ts'

export type Basket = { cash: string, sol: string, locked: string }
export type Rule = { thresholdBps: number, orderMicros: string }
export type Quote = {
  id: string, inputMint: string, outputMint: string, amountIn: string, amountOut: string,
  requestedAt: number, receivedAt: number, expiresAt: number, cluster: string
}
export type Mark = { receivedAt: number, observedAt: number | null, priceMicros: string, status: string }
export type Ghost = { basket: Basket, fired: boolean, misses: number, ledger: any[], peak: string, maxDrawdownPpm: number }
export const opening = { cash: '400000000', sol: '4000000000', locked: '0' }
export const SOL_SCALE = 1000000000n
export function ghost(basket: Basket = opening): Ghost {
  return { basket: { ...basket }, fired: false, misses: 0, ledger: [], peak: '0', maxDrawdownPpm: 0 }
}
export function value(b: Basket, price: string | null) {
  if (price === null && (BigInt(b.sol) !== 0n || BigInt(b.locked) !== 0n)) return null
  return String(BigInt(b.cash) + (BigInt(b.sol) + BigInt(b.locked)) * BigInt(price || '0') / SOL_SCALE)
}
export function validMark(m: Mark, now: number) {
  return m.status === 'fresh' && /^[1-9]\d{0,16}$/.test(m.priceMicros) && m.observedAt !== null &&
    m.observedAt <= m.receivedAt && m.receivedAt <= now && now - m.observedAt <= 120000
}
export function crossed(open: string, previous: string | null, price: string, bps: number) {
  if (previous === null) return bps === 0
  const boundary = BigInt(open) * BigInt(10000 - bps)
  return BigInt(previous) * 10000n > boundary && BigInt(price) * 10000n <= boundary
}
export function book(g: Ghost, eventId: string, q: Quote, decisionAt: number, now: number, expectedMint: string, amount: string) {
  if (g.ledger.some(it => it.eventId === eventId)) return 'duplicate'
  if (!q || q.cluster !== 'solana-mainnet' || q.inputMint !== expectedMint || q.amountIn !== amount ||
      ![SOL, USDC].includes(expectedMint) || q.outputMint !== (expectedMint === SOL ? USDC : SOL) ||
      !/^[1-9]\d{0,19}$/.test(q.amountIn) || !/^[1-9]\d{0,19}$/.test(q.amountOut) ||
      q.requestedAt < decisionAt || q.receivedAt < q.requestedAt || q.receivedAt > now || now >= q.expiresAt) return 'unfilled_quote'
  const buy = expectedMint === USDC
  const cashDelta = buy ? -BigInt(q.amountIn) : BigInt(q.amountOut)
  const solDelta = buy ? BigInt(q.amountOut) : -BigInt(q.amountIn)
  const cash = BigInt(g.basket.cash) + cashDelta
  const sol = BigInt(g.basket.sol) + solDelta
  if (cash < 0n || sol < 0n) return 'unfilled_balance'
  g.basket = { ...g.basket, cash: String(cash), sol: String(sol) }
  g.ledger.push({ eventId, quoteId: q.id, cashDelta: String(cashDelta), solDelta: String(solDelta), receivedAt: q.receivedAt })
  return buy ? 'BUY' : 'SELL'
}
export function valuation(g: Ghost, price: string | null) {
  const v = value(g.basket, price)
  if (v !== null) {
    const n = BigInt(v)
    if (n > BigInt(g.peak)) g.peak = v
    const peak = BigInt(g.peak)
    if (peak > 0n) g.maxDrawdownPpm = Math.max(g.maxDrawdownPpm, Number((peak-n)*1000000n/peak))
  }
  return v
}
export function matchState(basket: Basket = opening) {
  return { a: ghost(basket), b: ghost(basket), baseline: ghost(basket), open: null as string|null, previous: null as string|null,
    rounds: [] as any[], turningPoint: null as any, firstValue: null as string|null }
}
export function runRound(s: ReturnType<typeof matchState>, eventId: string, rules: Rule[], mark: Mark, quotes: Map<string,Quote>, now: number) {
  if (s.rounds.some(row => row.eventId === eventId)) return
  const fresh = validMark(mark, now)
  const price = fresh ? mark.priceMicros : null
  if (price !== null) s.open ??= price
  const decisions = [s.a, s.b].map((g, i) => {
    const r = rules[i]
    if (!fresh) return { action: 'HOLD', reason: 'stale_or_unknown' }
    if (g.fired || !crossed(s.open!, s.previous, price!, r.thresholdBps)) return { action: 'HOLD', reason: g.fired ? 'first_crossing_used' : 'threshold_not_crossed' }
    g.fired = true
    const q = quotes.get(r.orderMicros)
    const event = eventId + (i ? '/B' : '/A')
    const result = q ? book(g, event, q, mark.receivedAt, now, USDC, r.orderMicros) : 'unfilled_no_route'
    if (result !== 'BUY') g.misses++
    return { action: result === 'BUY' ? 'BUY' : 'UNFILLED', reason: result === 'BUY' ? (r.thresholdBps === 0 ? 'buy_at_open' : 'first_crossing') : result, quoteId: q?.id ?? null }
  })
  const [va, vb, vh] = [s.a,s.b,s.baseline].map(g => valuation(g, price))
  if (vh !== null) s.firstValue ??= vh
  const gap = va !== null && vb !== null ? String(BigInt(va)-BigInt(vb)) : null
  const row = { eventId, utc: new Date(now).toISOString(), observedUtc: mark.observedAt === null ? null : new Date(mark.observedAt).toISOString(),
    status: fresh ? 'marked' : 'unvalued', decisions, valueAMicros: va, valueBMicros: vb, valueHoldMicros: vh, gapMicros: gap }
  const prev = s.rounds.at(-1)
  if (prev?.gapMicros != null && gap !== null) {
    const change = BigInt(gap) - BigInt(prev.gapMicros)
    const magnitude = change >= 0n ? change : -change
    if (magnitude > 0n && (!s.turningPoint || magnitude > BigInt(s.turningPoint.magnitude))) {
      const divergence = s.rounds.findLast(r => r.decisions[0].action !== r.decisions[1].action)
      s.turningPoint = { eventId, previousEventId: prev.eventId, lastDivergenceEventId: divergence?.eventId ?? (decisions[0].action !== decisions[1].action ? eventId : null),
        deltaGapMicros: String(change), magnitude: String(magnitude) }
    }
  }
  if (price !== null) s.previous = price
  s.rounds.push(row)
}
