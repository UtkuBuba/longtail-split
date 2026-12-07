// Pure pricing math: fiat share -> USDC the host receives -> amount of the payer's token,
// plus liquidity / price-impact warnings. No I/O here so it is unit-tested directly.

export interface PoolLiquidity {
  // Sum of reserve_in_usd over the token's top pools (what a router can draw on).
  totalReserveUsd: number
  topPoolReserveUsd: number
  topPoolName: string | null
  volume24hUsd: number
  poolCount: number
}

export type Severity = 'info' | 'warn' | 'danger'

export interface QuoteWarning {
  code: 'THIN_LIQUIDITY' | 'HIGH_IMPACT' | 'VOLATILE' | 'LOW_VOLUME' | 'NO_LIQUIDITY_DATA' | 'IMPACT_TOO_HIGH'
  severity: Severity
  message: string
}

export interface QuoteInput {
  fiat: string
  fiatAmount: number
  // 1 USDC expressed in the bill's fiat (CoinGecko simple/price usd-coin vs fiat).
  usdcPriceInFiat: number
  // USD prices from CoinGecko.
  usdcPriceUsd: number
  tokenPriceUsd: number
  token: { symbol: string; decimals: number }
  liquidity: PoolLiquidity | null
  change24hPct: number | null
}

export interface QuoteMath {
  usdcRaw: bigint
  usdcAmount: number
  valueUsd: number
  // Amount at the CoinGecko mid price, before impact.
  tokenAmountMid: number
  // What the devnet desk charges: mid price plus estimated price impact.
  tokenRaw: bigint
  tokenAmount: number
  priceImpactPct: number
  // Slippage tolerance for the mainnet Jupiter route (bps).
  slippageBps: number
  // Upper bound the payer may spend on mainnet: mid * (1 + slippage).
  maxTokenRaw: bigint
  fiatPerToken: number
  warnings: QuoteWarning[]
  blocked: boolean
}

export const THRESHOLDS = {
  thinLiquidityUsd: 100_000,
  lowVolumeUsd: 10_000,
  impactWarnPct: 1,
  impactDangerPct: 5,
  impactBlockPct: 15,
  volatilePct: 10,
  minSlippageBps: 50,
  maxSlippageBps: 1500,
} as const

export function toRaw(amount: number, decimals: number, mode: 'ceil' | 'floor' = 'ceil'): bigint {
  if (!Number.isFinite(amount) || amount < 0) throw new Error('invalid amount')
  const scaled = amount * 10 ** decimals
  const nearest = Math.round(scaled)
  // Treat values within 1e-6 of an integer as that integer (float noise).
  if (Math.abs(scaled - nearest) < 1e-6) return BigInt(nearest)
  return BigInt(mode === 'ceil' ? Math.ceil(scaled) : Math.floor(scaled))
}

export function fromRaw(raw: bigint, decimals: number): number {
  return Number(raw) / 10 ** decimals
}

// Constant-product estimate of the price impact of selling `valueUsd` into pools that
// hold `reserveUsd` in total (half of it on the side we buy).
export function estimateImpactPct(valueUsd: number, reserveUsd: number): number {
  if (reserveUsd <= 0) return 100
  const half = reserveUsd / 2
  return (valueUsd / (half + valueUsd)) * 100
}

export function computeQuote(q: QuoteInput): QuoteMath {
  if (!(q.fiatAmount > 0)) throw new Error('fiatAmount must be > 0')
  if (!(q.usdcPriceInFiat > 0) || !(q.tokenPriceUsd > 0) || !(q.usdcPriceUsd > 0)) throw new Error('missing price')

  const usdcRaw = toRaw(q.fiatAmount / q.usdcPriceInFiat, 6, 'ceil')
  const usdcAmount = fromRaw(usdcRaw, 6)
  const valueUsd = usdcAmount * q.usdcPriceUsd
  const isUsdc = q.token.symbol === 'USDC'

  const tokenAmountMid = isUsdc ? usdcAmount : valueUsd / q.tokenPriceUsd
  const warnings: QuoteWarning[] = []
  let impact = 0

  if (!isUsdc) {
    if (!q.liquidity || q.liquidity.poolCount === 0) {
      warnings.push({ code: 'NO_LIQUIDITY_DATA', severity: 'warn', message: 'CoinGecko lists no DEX pools for this token. The price may not be executable.' })
    } else {
      impact = estimateImpactPct(valueUsd, q.liquidity.totalReserveUsd)
      if (q.liquidity.totalReserveUsd < THRESHOLDS.thinLiquidityUsd) {
        warnings.push({ code: 'THIN_LIQUIDITY', severity: 'warn', message: `Thin liquidity: only $${fmt(q.liquidity.totalReserveUsd)} in its top pools.` })
      }
      if (q.liquidity.volume24hUsd < THRESHOLDS.lowVolumeUsd) {
        warnings.push({ code: 'LOW_VOLUME', severity: 'info', message: `Low trading volume: $${fmt(q.liquidity.volume24hUsd)} in 24h.` })
      }
    }
    if (impact >= THRESHOLDS.impactBlockPct) {
      warnings.push({ code: 'IMPACT_TOO_HIGH', severity: 'danger', message: `Paying with ${q.token.symbol} would move its price ~${impact.toFixed(1)}%. Pick another token.` })
    } else if (impact >= THRESHOLDS.impactWarnPct) {
      warnings.push({
        code: 'HIGH_IMPACT',
        severity: impact >= THRESHOLDS.impactDangerPct ? 'danger' : 'warn',
        message: `Estimated price impact ~${impact.toFixed(2)}%: you pay more ${q.token.symbol} than the mid price.`,
      })
    }
    if (q.change24hPct != null && Math.abs(q.change24hPct) >= THRESHOLDS.volatilePct) {
      warnings.push({ code: 'VOLATILE', severity: 'info', message: `${q.token.symbol} moved ${q.change24hPct > 0 ? '+' : ''}${q.change24hPct.toFixed(1)}% in 24h.` })
    }
  }

  const tokenAmount = tokenAmountMid * (1 + impact / 100)
  const tokenRaw = toRaw(tokenAmount, q.token.decimals, 'ceil')
  const slippageBps = isUsdc
    ? 0
    : clamp(Math.ceil(impact * 2 * 100) + THRESHOLDS.minSlippageBps, THRESHOLDS.minSlippageBps, THRESHOLDS.maxSlippageBps)
  const maxTokenRaw = toRaw(tokenAmountMid * (1 + slippageBps / 10_000), q.token.decimals, 'ceil')

  return {
    usdcRaw,
    usdcAmount,
    valueUsd,
    tokenAmountMid,
    tokenRaw,
    tokenAmount: fromRaw(tokenRaw, q.token.decimals),
    priceImpactPct: impact,
    slippageBps,
    maxTokenRaw,
    fiatPerToken: (q.tokenPriceUsd / q.usdcPriceUsd) * q.usdcPriceInFiat,
    warnings,
    blocked: impact >= THRESHOLDS.impactBlockPct,
  }
}

function clamp(n: number, lo: number, hi: number) {
  return Math.max(lo, Math.min(hi, n))
}

function fmt(n: number): string {
  if (n >= 1e6) return `${(n / 1e6).toFixed(1)}M`
  if (n >= 1e3) return `${(n / 1e3).toFixed(0)}k`
  return n.toFixed(0)
}

// Aggregate GeckoTerminal-style pool objects (CoinGecko onchain API) into liquidity stats.
export function aggregatePools(
  pools: Array<{ attributes: { name?: string; reserve_in_usd?: string | null; volume_usd?: { h24?: string | null } } }>,
  top = 5,
): PoolLiquidity {
  const parsed = pools
    .map((p) => ({
      name: p.attributes.name ?? null,
      reserve: Number(p.attributes.reserve_in_usd ?? 0) || 0,
      volume: Number(p.attributes.volume_usd?.h24 ?? 0) || 0,
    }))
    .sort((a, b) => b.reserve - a.reserve)
  const best = parsed.slice(0, top)
  return {
    totalReserveUsd: best.reduce((s, p) => s + p.reserve, 0),
    topPoolReserveUsd: best[0]?.reserve ?? 0,
    topPoolName: best[0]?.name ?? null,
    volume24hUsd: parsed.reduce((s, p) => s + p.volume, 0),
    poolCount: parsed.length,
  }
}
