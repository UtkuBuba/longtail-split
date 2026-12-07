// Thin CoinGecko client. The API key lives only in the Worker's secrets.
//
// - COINGECKO_API_KEY + COINGECKO_PLAN=pro  -> pro-api.coingecko.com (Analyst plan key)
// - COINGECKO_API_KEY + COINGECKO_PLAN=demo -> api.coingecko.com with the demo header
// - no key (local development only)          -> keyless public api.coingecko.com, and the
//   onchain endpoints through GeckoTerminal's public API (CoinGecko's onchain data, same shape)

export interface CgEnv {
  COINGECKO_API_KEY?: string
  COINGECKO_PLAN?: string
}

export class CoinGeckoError extends Error {
  constructor(
    message: string,
    readonly status: number,
  ) {
    super(message)
  }
}

type CacheEntry = { at: number; ttl: number; value: unknown }
const memo = new Map<string, CacheEntry>()
// COINGECKO_PLAN=auto (default): try the pro root first; a demo key gets a 400/401 there, after
// which this isolate uses the demo root.
let demoDetected = false

export class CoinGecko {
  private readonly base: string
  private readonly onchainBase: string
  private readonly headers: Record<string, string>
  readonly mode: 'pro' | 'demo' | 'public'

  private readonly key: string | undefined
  private readonly plan: string

  constructor(
    env: CgEnv,
    private readonly fetchImpl: typeof fetch = (input, init) => fetch(input, init),
  ) {
    const key = env.COINGECKO_API_KEY?.trim() || undefined
    this.key = key
    this.plan = env.COINGECKO_PLAN ?? 'auto'
    this.headers = { accept: 'application/json', 'user-agent': 'longtail-split-proxy/1.0' }
    if (key && this.plan !== 'demo' && !(this.plan === 'auto' && demoDetected)) {
      this.mode = 'pro'
      this.base = 'https://pro-api.coingecko.com/api/v3'
      this.onchainBase = `${this.base}/onchain`
      this.headers['x-cg-pro-api-key'] = key
    } else if (key) {
      this.mode = 'demo'
      this.base = 'https://api.coingecko.com/api/v3'
      this.onchainBase = `${this.base}/onchain`
      this.headers['x-cg-demo-api-key'] = key
    } else {
      this.mode = 'public'
      this.base = 'https://api.coingecko.com/api/v3'
      this.onchainBase = 'https://api.geckoterminal.com/api/v2'
    }
  }

  private async get<T>(url: string, ttlMs: number): Promise<T> {
    const hit = memo.get(url)
    const now = Date.now()
    if (hit && now - hit.at < hit.ttl) return hit.value as T
    let res = await this.fetchImpl(url, { headers: this.headers })
    if (this.mode === 'pro' && this.plan === 'auto' && (res.status === 400 || res.status === 401) && this.key) {
      demoDetected = true
      const demoUrl = url.replace('https://pro-api.coingecko.com', 'https://api.coingecko.com')
      res = await this.fetchImpl(demoUrl, { headers: { accept: 'application/json', 'user-agent': this.headers['user-agent'], 'x-cg-demo-api-key': this.key } })
    }
    if (!res.ok) {
      // Serve a stale value rather than fail the payer when CoinGecko rate-limits briefly.
      if (hit && now - hit.at < 10 * 60_000) return hit.value as T
      throw new CoinGeckoError(`CoinGecko ${res.status} for ${redact(url)}`, res.status)
    }
    const value = (await res.json()) as T
    memo.set(url, { at: now, ttl: ttlMs, value })
    if (memo.size > 500) memo.delete(memo.keys().next().value as string)
    return value
  }

  // { [id]: { [fiat]: price, [fiat_24h_change]: pct } }
  simplePrice(ids: string[], vs: string[]) {
    const q = new URLSearchParams({
      ids: [...new Set(ids)].sort().join(','),
      vs_currencies: [...new Set(vs)].sort().join(','),
      include_24hr_change: 'true',
      include_last_updated_at: 'true',
    })
    return this.get<Record<string, Record<string, number>>>(`${this.base}/simple/price?${q}`, 30_000)
  }

  // Top pools for a Solana mint (liquidity, 24h volume).
  async tokenPools(mint: string) {
    const r = await this.get<{ data?: Array<{ attributes: { name?: string; reserve_in_usd?: string; volume_usd?: { h24?: string } } }> }>(
      `${this.onchainBase}/networks/solana/tokens/${mint}/pools?page=1`,
      120_000,
    )
    return r.data ?? []
  }

  // Token metadata + onchain USD price for any Solana mint (the long tail).
  async tokenInfo(mint: string) {
    const r = await this.get<{
      data?: { attributes: { symbol?: string; name?: string; decimals?: number; price_usd?: string | null; image_url?: string | null; coingecko_coin_id?: string | null } }
    }>(`${this.onchainBase}/networks/solana/tokens/${mint}`, 120_000)
    const a = r.data?.attributes
    if (!a) throw new CoinGeckoError('token not found', 404)
    return {
      symbol: a.symbol ?? '?',
      name: a.name ?? '?',
      decimals: a.decimals ?? 0,
      priceUsd: a.price_usd ? Number(a.price_usd) : null,
      image: a.image_url && a.image_url !== 'missing.png' ? a.image_url : null,
      coingeckoId: a.coingecko_coin_id ?? null,
    }
  }

  // Price history for the sparkline: [[ms, price], ...]
  async marketChart(id: string, vs: string, days: number) {
    const q = new URLSearchParams({ vs_currency: vs, days: String(days) })
    const r = await this.get<{ prices?: [number, number][] }>(`${this.base}/coins/${id}/market_chart?${q}`, 300_000)
    return r.prices ?? []
  }

  // Coin images for the built-in token list.
  async coinImages(ids: string[]) {
    const q = new URLSearchParams({ vs_currency: 'usd', ids: ids.join(','), per_page: String(ids.length) })
    const r = await this.get<Array<{ id: string; image: string }>>(`${this.base}/coins/markets?${q}`, 3_600_000)
    return Object.fromEntries(r.map((c) => [c.id, c.image]))
  }
}

function redact(url: string) {
  return url.replace(/(api_key|x_cg_[a-z_]+)=[^&]+/gi, '$1=***')
}

export function clearCoinGeckoCache() {
  memo.clear()
}
