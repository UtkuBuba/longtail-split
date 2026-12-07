import { Hono, type Context } from 'hono'
import { address, createSolanaRpc, isAddress, type Address } from '@solana/kit'
import { hasSeekerGenesisToken } from '@solana-mobile/skr-genesis-token'
import { CoinGecko, CoinGeckoError } from './coingecko.ts'
import { aggregatePools, computeQuote, toRaw, type PoolLiquidity } from './quote.ts'
import { signToken, verifyToken } from './sign.ts'
import { buildDeskTransaction, buildFaucetTransaction, deskSignerFromSecret, lifetime } from './desk.ts'
import { buildJupiterTransaction } from './jupiter.ts'
import { FAVICON_PNG_B64 } from './favicon.ts'
import { FIATS, parseDevnetMints, TOKENS, tokenBySymbol, USDC_MAINNET, type Cluster, type TokenInfo } from './tokens.ts'

export interface Env {
  CLUSTER?: string
  COINGECKO_API_KEY?: string
  COINGECKO_PLAN?: string
  QUOTE_SECRET: string
  DESK_SECRET_KEY?: string
  DEVNET_MINTS?: string
  DEVNET_RPC_URL?: string
  MAINNET_RPC_URL?: string
  RATE_KV?: KVNamespace
}

type C = Context<{ Bindings: Env }>

const QUOTE_TTL_MS = 45_000
const ATTRIBUTION = { text: 'Price data by CoinGecko', url: 'https://www.coingecko.com/en/api' }

const app = new Hono<{ Bindings: Env }>()

const cluster = (env: Env): Cluster => (env.CLUSTER === 'mainnet' ? 'mainnet' : 'devnet')
const cg = (env: Env) => new CoinGecko(env)
// api.*.solana.com block requests from Cloudflare Workers ("Your IP or provider is blocked"),
// so the defaults are public endpoints that accept them. Override with your own RPC URLs.
const DEFAULT_RPC = { devnet: 'https://solana-devnet.api.onfinality.io/public', mainnet: 'https://solana-rpc.publicnode.com' }
const rpcFor = (env: Env, c: Cluster) =>
  createSolanaRpc(c === 'mainnet' ? env.MAINNET_RPC_URL || DEFAULT_RPC.mainnet : env.DEVNET_RPC_URL || DEFAULT_RPC.devnet, {
    headers: { 'user-agent': 'longtail-split-proxy/1.0' },
  })

function mintFor(env: Env, t: TokenInfo): string | null {
  if (cluster(env) === 'mainnet') return t.native ? null : t.mainnetMint
  if (t.native) return null
  return parseDevnetMints(env.DEVNET_MINTS)[t.symbol] ?? null
}

function usdcMint(env: Env): string {
  return cluster(env) === 'mainnet' ? USDC_MAINNET : parseDevnetMints(env.DEVNET_MINTS).USDC
}

function bad(c: C, status: 400 | 403 | 404 | 409 | 410 | 429 | 502 | 503, error: string) {
  return c.json({ error }, status)
}

function addr(v: unknown): Address | null {
  return typeof v === 'string' && isAddress(v) ? address(v) : null
}

// Fixed-window rate limit; KV in production, memory when running locally without KV.
const localHits = new Map<string, { n: number; until: number }>()
async function limited(env: Env, key: string, max: number, windowSec: number): Promise<boolean> {
  const now = Date.now()
  if (!env.RATE_KV) {
    const h = localHits.get(key)
    if (!h || h.until < now) {
      localHits.set(key, { n: 1, until: now + windowSec * 1000 })
      return false
    }
    h.n++
    return h.n > max
  }
  const k = `rl:${key}:${Math.floor(now / 1000 / windowSec)}`
  const n = Number((await env.RATE_KV.get(k)) ?? '0') + 1
  await env.RATE_KV.put(k, String(n), { expirationTtl: Math.max(60, windowSec) })
  return n > max
}

const ip = (c: C) => c.req.header('cf-connecting-ip') ?? 'local'

app.onError((err, c) => {
  console.error(err)
  if (err instanceof CoinGeckoError) return c.json({ error: 'Price source unavailable, try again in a moment.' }, 503)
  return c.json({ error: 'Internal error' }, 500)
})

app.get('/', (c) => c.json({ name: 'longtail-split-proxy', ok: true, attribution: ATTRIBUTION }))

const favicon = Uint8Array.from(atob(FAVICON_PNG_B64), (c) => c.charCodeAt(0))
app.get('/favicon.ico', () => new Response(favicon, { headers: { 'content-type': 'image/png', 'cache-control': 'public, max-age=86400' } }))

app.get('/v1/health', (c) => c.json({ ok: true, cluster: cluster(c.env), coingecko: cg(c.env).mode }))

app.get('/v1/config', async (c) => {
  const images = await cg(c.env)
    .coinImages(TOKENS.map((t) => t.coingeckoId))
    .catch(() => ({}) as Record<string, string>)
  return c.json({
    cluster: cluster(c.env),
    usdcMint: usdcMint(c.env),
    fiats: FIATS,
    attribution: ATTRIBUTION,
    tokens: TOKENS.map((t) => ({
      symbol: t.symbol,
      name: t.name,
      decimals: t.decimals,
      coingeckoId: t.coingeckoId,
      mint: mintFor(c.env, t),
      mainnetMint: t.mainnetMint,
      native: !!t.native,
      image: images[t.coingeckoId] ?? null,
      faucetAmount: cluster(c.env) === 'devnet' ? t.faucetAmount : 0,
    })),
  })
})

app.get('/v1/prices', async (c) => {
  const fiat = (c.req.query('fiat') ?? 'usd').toLowerCase()
  if (!FIATS.includes(fiat)) return bad(c, 400, 'unsupported fiat')
  const p = await cg(c.env).simplePrice(
    TOKENS.map((t) => t.coingeckoId),
    [fiat, 'usd'],
  )
  return c.json({
    fiat,
    attribution: ATTRIBUTION,
    tokens: Object.fromEntries(
      TOKENS.map((t) => {
        const r = p[t.coingeckoId] ?? {}
        return [t.symbol, { fiat: r[fiat] ?? null, usd: r.usd ?? null, change24h: r[`${fiat}_24h_change`] ?? r.usd_24h_change ?? null, updatedAt: r.last_updated_at ?? null }]
      }),
    ),
  })
})

app.get('/v1/chart', async (c) => {
  const t = tokenBySymbol(c.req.query('symbol') ?? '')
  const fiat = (c.req.query('fiat') ?? 'usd').toLowerCase()
  const days = Math.min(30, Math.max(1, Number(c.req.query('days') ?? '1') || 1))
  if (!t || !FIATS.includes(fiat)) return bad(c, 400, 'bad symbol or fiat')
  const prices = await cg(c.env).marketChart(t.coingeckoId, fiat, days)
  const step = Math.max(1, Math.floor(prices.length / 48))
  return c.json({ symbol: t.symbol, fiat, days, attribution: ATTRIBUTION, points: prices.filter((_, i) => i % step === 0 || i === prices.length - 1) })
})

async function liquidityFor(env: Env, mainnetMint: string): Promise<PoolLiquidity | null> {
  try {
    return aggregatePools(await cg(env).tokenPools(mainnetMint))
  } catch (e) {
    console.warn('pools unavailable', mainnetMint, e)
    return null
  }
}

app.get('/v1/liquidity', async (c) => {
  const t = tokenBySymbol(c.req.query('symbol') ?? '')
  if (!t) return bad(c, 400, 'bad symbol')
  return c.json({ symbol: t.symbol, attribution: ATTRIBUTION, liquidity: await liquidityFor(c.env, t.mainnetMint) })
})

// Long tail (mainnet mode): price any SPL mint the payer holds, straight from CoinGecko onchain data.
app.get('/v1/token/:mint', async (c) => {
  const mint = addr(c.req.param('mint'))
  if (!mint) return bad(c, 400, 'bad mint')
  const info = await cg(c.env).tokenInfo(mint)
  return c.json({ mint, ...info, liquidity: await liquidityFor(c.env, mint), attribution: ATTRIBUTION })
})

interface QuoteClaims {
  v: 1
  cluster: Cluster
  payer: string
  host: string
  reference: string
  billId: string
  seat: number
  symbol: string
  payMint: string | null
  payRaw: string
  payDecimals: number
  usdcRaw: string
  slippageBps: number
  exp: number
}

app.post('/v1/quote', async (c) => {
  const b = await c.req.json<Record<string, unknown>>().catch(() => ({}) as Record<string, unknown>)
  const fiat = String(b.fiat ?? '').toLowerCase()
  const fiatAmount = Number(b.fiatAmount)
  const payer = addr(b.payer)
  const host = addr(b.host)
  const reference = addr(b.reference)
  const billId = String(b.billId ?? '')
  const seat = Number(b.seat)
  if (!FIATS.includes(fiat) || !(fiatAmount > 0) || fiatAmount > 1e9) return bad(c, 400, 'bad fiat amount')
  if (!payer || !host || !reference) return bad(c, 400, 'bad payer, host or reference')
  if (!/^[A-Za-z0-9_-]{8,32}$/.test(billId) || !Number.isInteger(seat) || seat < 0 || seat > 99) return bad(c, 400, 'bad bill or seat')
  if (payer === host) return bad(c, 400, 'host cannot pay their own bill')

  const env = c.env
  const cl = cluster(env)
  let symbol: string
  let decimals: number
  let mainnetMint: string
  let payMint: string | null
  let coingeckoId: string | null
  const t = typeof b.token === 'string' ? tokenBySymbol(b.token) : undefined
  if (t) {
    symbol = t.symbol
    decimals = t.decimals
    mainnetMint = t.mainnetMint
    coingeckoId = t.coingeckoId
    payMint = mintFor(env, t)
    if (!t.native && !payMint) return bad(c, 503, 'devnet demo mints not configured')
  } else if (cl === 'mainnet' && addr(b.token)) {
    const info = await cg(env).tokenInfo(String(b.token))
    symbol = info.symbol.toUpperCase()
    decimals = info.decimals
    mainnetMint = payMint = String(b.token)
    coingeckoId = info.coingeckoId
  } else {
    return bad(c, 400, 'unknown token')
  }

  const ids = ['usd-coin', ...(coingeckoId ? [coingeckoId] : [])]
  const prices = await cg(env).simplePrice(ids, [fiat, 'usd'])
  let tokenPriceUsd = coingeckoId ? prices[coingeckoId]?.usd : undefined
  if (!tokenPriceUsd) tokenPriceUsd = (await cg(env).tokenInfo(mainnetMint)).priceUsd ?? undefined
  const usdc = prices['usd-coin']
  if (!usdc?.[fiat] || !usdc.usd || !tokenPriceUsd) return bad(c, 502, 'no price for this token')

  const liquidity = symbol === 'USDC' ? null : await liquidityFor(env, mainnetMint)
  const change = coingeckoId ? (prices[coingeckoId]?.usd_24h_change ?? null) : null
  const q = computeQuote({
    fiat,
    fiatAmount,
    usdcPriceInFiat: usdc[fiat],
    usdcPriceUsd: usdc.usd,
    tokenPriceUsd,
    token: { symbol, decimals },
    liquidity,
    change24hPct: change,
  })

  // Devnet desk fills at mid + impact. Mainnet: Jupiter ExactOut, payer spends at most maxTokenRaw.
  const payRaw = cl === 'devnet' ? q.tokenRaw : q.maxTokenRaw
  const exp = Date.now() + QUOTE_TTL_MS
  const claims: QuoteClaims = {
    v: 1,
    cluster: cl,
    payer,
    host,
    reference,
    billId,
    seat,
    symbol,
    payMint,
    payRaw: payRaw.toString(),
    payDecimals: decimals,
    usdcRaw: q.usdcRaw.toString(),
    slippageBps: q.slippageBps,
    exp,
  }
  return c.json({
    quote: {
      fiat,
      fiatAmount,
      symbol,
      usdcAmount: q.usdcAmount,
      usdcRaw: q.usdcRaw.toString(),
      valueUsd: q.valueUsd,
      tokenAmountMid: q.tokenAmountMid,
      tokenAmount: cl === 'devnet' ? q.tokenAmount : Number(q.maxTokenRaw) / 10 ** decimals,
      tokenRaw: payRaw.toString(),
      priceImpactPct: q.priceImpactPct,
      slippageBps: q.slippageBps,
      fiatPerToken: q.fiatPerToken,
      usdcPriceInFiat: usdc[fiat],
      tokenPriceUsd,
      change24hPct: change,
      liquidity,
      warnings: q.warnings,
      blocked: q.blocked,
      expiresAt: exp,
      settlement: cl === 'devnet' ? 'devnet-desk' : 'jupiter-exact-out',
    },
    quoteToken: q.blocked ? null : await signToken(env.QUOTE_SECRET, claims),
    attribution: ATTRIBUTION,
  })
})

// Solana Pay transaction-request style: POST { account, quoteToken } -> { transaction, message }
app.post('/v1/pay-tx', async (c) => {
  const b = await c.req.json<Record<string, unknown>>().catch(() => ({}) as Record<string, unknown>)
  const account = addr(b.account)
  if (!account || typeof b.quoteToken !== 'string') return bad(c, 400, 'bad request')
  const claims = await verifyToken<QuoteClaims>(c.env.QUOTE_SECRET, b.quoteToken)
  if (!claims) return bad(c, 410, 'Quote expired. Refresh the price and try again.')
  if (claims.payer !== account) return bad(c, 403, 'quote belongs to another wallet')
  if (claims.cluster !== cluster(c.env)) return bad(c, 409, 'cluster mismatch')
  if (await limited(c.env, `paytx:${ip(c)}`, 60, 3600)) return bad(c, 429, 'Too many payment attempts, try again later.')

  const env = c.env
  if (claims.cluster === 'devnet') {
    if (!env.DESK_SECRET_KEY) return bad(c, 503, 'desk not configured')
    const desk = await deskSignerFromSecret(env.DESK_SECRET_KEY)
    const bh = await lifetime(typeof b.blockhash === 'string' ? null : rpcFor(env, 'devnet'), typeof b.blockhash === 'string' ? b.blockhash : null)
    const transaction = await buildDeskTransaction(bh, desk, {
      payer: account,
      host: address(claims.host),
      reference: address(claims.reference),
      usdcMint: address(usdcMint(env)),
      usdcRaw: BigInt(claims.usdcRaw),
      payMint: claims.payMint ? address(claims.payMint) : null,
      payRaw: BigInt(claims.payRaw),
      payDecimals: claims.payDecimals,
      billId: claims.billId,
      seat: claims.seat,
    })
    return c.json({ transaction, message: `Pay seat ${claims.seat + 1} with ${claims.symbol}`, feePayer: desk.address })
  }

  const { transaction, maxInAmount } = await buildJupiterTransaction(rpcFor(env, 'mainnet'), {
    payer: account,
    host: address(claims.host),
    reference: address(claims.reference),
    usdcMint: address(USDC_MAINNET),
    usdcRaw: BigInt(claims.usdcRaw),
    inputMint: address(claims.payMint ?? 'So11111111111111111111111111111111111111112'),
    slippageBps: claims.slippageBps,
    billId: claims.billId,
    seat: claims.seat,
  })
  return c.json({ transaction, message: `Pay seat ${claims.seat + 1} with ${claims.symbol}`, maxInAmount, feePayer: account })
})

app.post('/v1/faucet', async (c) => {
  const env = c.env
  if (cluster(env) !== 'devnet') return bad(c, 404, 'faucet is devnet only')
  const b = await c.req.json<Record<string, unknown>>().catch(() => ({}) as Record<string, unknown>)
  const account = addr(b.account)
  if (!account) return bad(c, 400, 'bad account')
  if (!env.DESK_SECRET_KEY) return bad(c, 503, 'desk not configured')
  if ((await limited(env, `faucet:${account}`, 1, 6 * 3600)) || (await limited(env, `faucet-ip:${ip(c)}`, 10, 24 * 3600))) {
    return bad(c, 429, 'Demo tokens already sent to this wallet. Try again in a few hours.')
  }
  const mints = parseDevnetMints(env.DEVNET_MINTS)
  const grants = TOKENS.filter((t) => !t.native && t.faucetAmount > 0 && mints[t.symbol]).map((t) => ({
    mint: address(mints[t.symbol]),
    raw: toRaw(t.faucetAmount, t.decimals),
    decimals: t.decimals,
  }))
  const desk = await deskSignerFromSecret(env.DESK_SECRET_KEY)
  const rpc = rpcFor(env, 'devnet')
  const clientBh = typeof b.blockhash === 'string' ? b.blockhash : null
  const { transaction, signature } = await buildFaucetTransaction(await lifetime(clientBh ? null : rpc, clientBh), desk, account, grants)
  // With a client blockhash the phone submits the (fully signed) transaction itself.
  if (!clientBh) await rpc.sendTransaction(transaction as never, { encoding: 'base64', preflightCommitment: 'confirmed' }).send()
  return c.json({ signature, transaction: clientBh ? transaction : null, tokens: TOKENS.filter((t) => t.faucetAmount > 0).map((t) => ({ symbol: t.symbol, amount: t.faucetAmount })) })
})

const seekerCache = new Map<string, { at: number; seeker: boolean }>()
// Seeker Genesis Token check (mainnet). The badge is bound to the address the payment goes
// to, so a host cannot borrow someone else's badge: the money would go to that someone.
app.get('/v1/seeker/:address', async (c) => {
  const a = addr(c.req.param('address'))
  if (!a) return bad(c, 400, 'bad address')
  const hit = seekerCache.get(a)
  if (hit && Date.now() - hit.at < 10 * 60_000) return c.json({ address: a, seeker: hit.seeker, cached: true })
  try {
    const seeker = await hasSeekerGenesisToken(rpcFor(c.env, 'mainnet'), a)
    seekerCache.set(a, { at: Date.now(), seeker })
    return c.json({ address: a, seeker })
  } catch (e) {
    console.warn('sgt check failed', e)
    return bad(c, 503, 'Seeker check unavailable')
  }
})

export default app
