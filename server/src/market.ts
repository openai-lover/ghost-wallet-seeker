import { createHash } from 'node:crypto'

export const SOL = 'So11111111111111111111111111111111111111112'
export const USDC = 'EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v'
const key = process.env.CG_API_KEY
export const ATTRIBUTION = key ? { text: 'Powered by CoinGecko API', url: 'https://www.coingecko.com/en/api' } :
  { text: 'On-chain data provided by GeckoTerminal', url: 'https://www.geckoterminal.com' }
const pro = process.env.CG_PLAN === 'pro'
const root = key ? (pro ? 'https://pro-api.coingecko.com/api/v3/onchain' : 'https://api.coingecko.com/api/v3/onchain') : 'https://api.geckoterminal.com/api/v2'
const geckoHeaders = key ? { [pro ? 'x-cg-pro-api-key' : 'x-cg-demo-api-key']: key } : {}
const cooldown = new Map<string, number>()
export const digest = (s: string) => createHash('sha256').update(s).digest('hex')
async function get(url: string, headers: Record<string,string> = {}) {
  const host = new URL(url).host
  if ((cooldown.get(host) ?? 0) > Date.now()) throw Error('provider_backoff')
  const requestedAt = Date.now()
  const r = await fetch(url, { headers, signal: AbortSignal.timeout(9000), redirect: 'error' })
  if (r.status === 429) {
    const retry = Number(r.headers.get('retry-after'))
    cooldown.set(host, Date.now() + (retry > 0 ? Math.min(retry, 3600) : 60) * 1000)
  }
  if (!r.ok) throw Error('provider_http_' + r.status)
  const body = await r.text()
  return { json: JSON.parse(body), evidence: { url, requestedAt, receivedAt: Date.now(), sha256: digest(body) } }
}

export async function discoverPool() {
  const r = await get(root + '/networks/solana/tokens/' + SOL + '/pools?page=1', geckoHeaders)
  const pool = r.json.data.find((p: any) => {
    const rel = p.relationships
    return rel.base_token.data.id === 'solana_' + SOL && rel.quote_token.data.id === 'solana_' + USDC
  })
  if (!pool) throw Error('no_supported_pool')
  return { id: pool.attributes.address as string, evidence: r.evidence }
}
let chosen: Awaited<ReturnType<typeof discoverPool>> | undefined
export async function market(includeTokenReference=false) {
  chosen ??= await discoverPool()
  const trades = await get(root + '/networks/solana/pools/' + chosen.id + '/trades?trade_volume_in_usd_greater_than=10', geckoHeaders)
  const trade = trades.json.data.map((t: any) => t.attributes)
    .filter((t: any) => !t.is_anomalous && [SOL, USDC].includes(t.from_token_address) && [SOL, USDC].includes(t.to_token_address) && t.from_token_address !== t.to_token_address)
    .sort((a: any,b: any) => Date.parse(b.block_timestamp) - Date.parse(a.block_timestamp))[0]
  const last = trade ? Date.parse(trade.block_timestamp) : NaN
  const receivedAt = trades.evidence.receivedAt
  // The selected pool's actual last trade is the source for both mark and timestamp.
  const sol = trade && decimalAtoms(trade.from_token_address === SOL ? trade.from_token_amount : trade.to_token_amount, 9)
  const usd = trade && decimalAtoms(trade.from_token_address === USDC ? trade.from_token_amount : trade.to_token_amount, 6)
  const mark = sol && usd ? usd * 1000000000n / sol : 0n
  const tokens = includeTokenReference ? await get(root + '/simple/networks/solana/token_price/' + SOL + ',' + USDC + '?include_last_updated_at=true', geckoHeaders) : null
  return { provider: key ? 'CoinGecko' : 'GeckoTerminal by CoinGecko', attribution: ATTRIBUTION,
    network: 'solana-mainnet', baseMint: SOL, quoteMint: USDC, pool: chosen.id, observedAt: Number.isFinite(last) ? last : null,
    requestedAt: trades.evidence.requestedAt, receivedAt, priceMicros: String(mark),
    status: mark > 0n && last <= receivedAt && receivedAt - last <= 120000 ? 'fresh' : 'stale',
    simpleUsd: tokens?.json.data.attributes.token_prices, evidence: [chosen.evidence, ...(tokens ? [tokens.evidence] : []), trades.evidence] }
}
export function decimalAtoms(s: string, digits: number): bigint {
  if (!/^\d{1,20}(\.\d{1,40})?$/.test(s)) throw Error('invalid_provider_decimal')
  const [whole, fraction = ''] = s.split('.')
  return BigInt(whole + fraction.padEnd(digits, '0').slice(0, digits))
}
export async function poolHistory(pool: string, before?: number) {
  if (!/^[1-9A-HJ-NP-Za-km-z]{32,44}$/.test(pool)) throw Error('invalid_pool')
  const suffix = before === undefined ? '' : '&before_timestamp=' + Math.trunc(before)
  const r = await get(root + '/networks/solana/pools/' + pool + '/ohlcv/hour?aggregate=1&limit=48&currency=token&token=base' + suffix, geckoHeaders)
  if (r.json.meta.base.address !== SOL || r.json.meta.quote.address !== USDC) throw Error('pool_assets_changed')
  return { rows: r.json.data.attributes.ohlcv_list, evidence: r.evidence }
}
export async function quote(inputMint: string, amount: string) {
  if (![SOL, USDC].includes(inputMint) || !/^[1-9]\d{0,11}$/.test(amount)) throw Error('invalid_quote_input')
  const outputMint = inputMint === SOL ? USDC : SOL
  const params = new URLSearchParams({ inputMint, outputMint, amount })
  const r = await get('https://api.jup.ag/swap/v2/order?' + params, process.env.JUP_API_KEY ? { 'x-api-key': process.env.JUP_API_KEY } : {})
  const q = r.json
  if (q.inputMint !== inputMint || q.outputMint !== outputMint || q.inAmount !== amount || q.swapMode !== 'ExactIn' || !/^[1-9]\d{0,19}$/.test(q.outAmount) || !q.routePlan?.length || q.transaction) throw Error('no_valid_quote')
  const providerExpiry = q.expireAt ? Date.parse(q.expireAt) : Infinity
  if (Number.isNaN(providerExpiry)) throw Error('invalid_quote_expiration')
  return { id: q.quoteId || q.requestId || r.evidence.sha256, inputMint, outputMint, amountIn: amount,
    amountOut: q.outAmount as string, requestedAt: r.evidence.requestedAt, receivedAt: r.evidence.receivedAt,
    expiresAt: Math.min(providerExpiry, r.evidence.requestedAt + 10000), feeBps: q.feeBps ?? null, feeMint: q.feeMint ?? null,
    route: q.routePlan.map((leg: any) => leg.swapInfo.label), evidence: r.evidence, cluster: 'solana-mainnet' }
}
