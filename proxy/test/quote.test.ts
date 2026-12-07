import { describe, expect, it } from 'vitest'
import { aggregatePools, computeQuote, estimateImpactPct, fromRaw, THRESHOLDS, toRaw, type PoolLiquidity } from '../src/quote.ts'

const deepPools: PoolLiquidity = { totalReserveUsd: 50_000_000, topPoolReserveUsd: 30_000_000, topPoolName: 'X / USDC', volume24hUsd: 9_000_000, poolCount: 20 }

const base = {
  fiat: 'czk',
  usdcPriceInFiat: 22.5, // 1 USDC = 22.5 CZK
  usdcPriceUsd: 1,
  change24hPct: 1.2,
}

describe('toRaw / fromRaw', () => {
  it('rounds up by default and ignores float noise', () => {
    expect(toRaw(0.1 + 0.2, 6)).toBe(300000n)
    expect(toRaw(1.0000001, 6)).toBe(1000001n)
    expect(toRaw(1.0000001, 6, 'floor')).toBe(1000000n)
    expect(toRaw(25_000_000, 5)).toBe(2_500_000_000_000n)
  })
  it('rejects negatives and NaN', () => {
    expect(() => toRaw(-1, 6)).toThrow()
    expect(() => toRaw(Number.NaN, 6)).toThrow()
  })
  it('round-trips', () => {
    expect(fromRaw(toRaw(13.333334, 6), 6)).toBeCloseTo(13.333334, 6)
  })
})

describe('computeQuote', () => {
  it('converts a CZK share to USDC, rounding up so the host never gets less', () => {
    const q = computeQuote({ ...base, fiatAmount: 300, tokenPriceUsd: 1, token: { symbol: 'USDC', decimals: 6 }, liquidity: null })
    // 300 / 22.5 = 13.3333333 -> 13.333334 USDC
    expect(q.usdcRaw).toBe(13_333_334n)
    expect(q.tokenRaw).toBe(q.usdcRaw)
    expect(q.priceImpactPct).toBe(0)
    expect(q.slippageBps).toBe(0)
    expect(q.warnings).toEqual([])
  })

  it('prices a deep-liquidity token near mid with minimum slippage', () => {
    const q = computeQuote({ ...base, fiatAmount: 450, tokenPriceUsd: 0.2, token: { symbol: 'JUP', decimals: 6 }, liquidity: deepPools })
    expect(q.usdcAmount).toBe(20)
    expect(q.tokenAmountMid).toBeCloseTo(100, 6)
    expect(q.priceImpactPct).toBeLessThan(0.01)
    expect(q.tokenAmount).toBeGreaterThanOrEqual(100)
    expect(q.tokenAmount).toBeLessThan(100.01)
    expect(q.slippageBps).toBe(THRESHOLDS.minSlippageBps + 1)
    expect(q.warnings.map((w) => w.code)).toEqual([])
    expect(q.fiatPerToken).toBeCloseTo(4.5, 6)
  })

  it('warns on thin liquidity and charges the estimated impact', () => {
    const thin: PoolLiquidity = { totalReserveUsd: 20_000, topPoolReserveUsd: 20_000, topPoolName: 'MEME / SOL', volume24hUsd: 3_000, poolCount: 1 }
    const q = computeQuote({ ...base, fiatAmount: 2250, tokenPriceUsd: 0.01, token: { symbol: 'MEME', decimals: 6 }, liquidity: thin })
    // $100 into $10k on our side -> ~0.99% impact
    expect(q.priceImpactPct).toBeCloseTo((100 / 10_100) * 100, 6)
    const codes = q.warnings.map((w) => w.code)
    expect(codes).toContain('THIN_LIQUIDITY')
    expect(codes).toContain('LOW_VOLUME')
    expect(q.tokenAmount).toBeGreaterThan(q.tokenAmountMid)
    expect(q.blocked).toBe(false)
  })

  it('flags high impact as danger above 5% and blocks above 15%', () => {
    const tiny: PoolLiquidity = { totalReserveUsd: 2_000, topPoolReserveUsd: 2_000, topPoolName: null, volume24hUsd: 100, poolCount: 1 }
    const warn = computeQuote({ ...base, fiatAmount: 22.5 * 60, tokenPriceUsd: 1, token: { symbol: 'T', decimals: 6 }, liquidity: tiny })
    expect(warn.priceImpactPct).toBeGreaterThan(5)
    expect(warn.priceImpactPct).toBeLessThan(15)
    expect(warn.warnings.find((w) => w.code === 'HIGH_IMPACT')?.severity).toBe('danger')
    expect(warn.blocked).toBe(false)

    const blocked = computeQuote({ ...base, fiatAmount: 22.5 * 500, tokenPriceUsd: 1, token: { symbol: 'T', decimals: 6 }, liquidity: tiny })
    expect(blocked.blocked).toBe(true)
    expect(blocked.warnings.map((w) => w.code)).toContain('IMPACT_TOO_HIGH')
    expect(blocked.slippageBps).toBe(THRESHOLDS.maxSlippageBps)
  })

  it('warns when CoinGecko has no pools and when the token is volatile', () => {
    const q = computeQuote({ ...base, change24hPct: -18.4, fiatAmount: 100, tokenPriceUsd: 2, token: { symbol: 'X', decimals: 9 }, liquidity: null })
    expect(q.warnings.map((w) => w.code)).toEqual(['NO_LIQUIDITY_DATA', 'VOLATILE'])
    expect(q.warnings[1].message).toContain('-18.4%')
  })

  it('respects token decimals (BONK has 5)', () => {
    const q = computeQuote({ ...base, fiatAmount: 225, tokenPriceUsd: 0.000002, token: { symbol: 'BONK', decimals: 5 }, liquidity: deepPools })
    // $10 / 0.000002 = 5,000,000 BONK
    expect(q.tokenAmountMid).toBeCloseTo(5_000_000, 3)
    expect(q.tokenRaw % 1n).toBe(0n)
    expect(Number(q.tokenRaw) / 1e5).toBeGreaterThanOrEqual(5_000_000)
  })

  it('rejects zero amounts and missing prices', () => {
    expect(() => computeQuote({ ...base, fiatAmount: 0, tokenPriceUsd: 1, token: { symbol: 'USDC', decimals: 6 }, liquidity: null })).toThrow()
    expect(() => computeQuote({ ...base, fiatAmount: 10, tokenPriceUsd: 0, token: { symbol: 'X', decimals: 6 }, liquidity: null })).toThrow()
  })
})

describe('estimateImpactPct', () => {
  it('is zero-ish for tiny trades and grows with size', () => {
    expect(estimateImpactPct(1, 1_000_000)).toBeLessThan(0.001)
    expect(estimateImpactPct(10_000, 20_000)).toBe(50)
    expect(estimateImpactPct(5, 0)).toBe(100)
  })
})

describe('aggregatePools', () => {
  it('sums the top pools by reserve and all 24h volume', () => {
    const agg = aggregatePools(
      [
        { attributes: { name: 'A', reserve_in_usd: '100', volume_usd: { h24: '5' } } },
        { attributes: { name: 'B', reserve_in_usd: '300', volume_usd: { h24: '7' } } },
        { attributes: { name: 'C', reserve_in_usd: null, volume_usd: { h24: null } } },
      ],
      2,
    )
    expect(agg).toEqual({ totalReserveUsd: 400, topPoolReserveUsd: 300, topPoolName: 'B', volume24hUsd: 12, poolCount: 3 })
  })
})
