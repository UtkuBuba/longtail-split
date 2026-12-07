// Tokens the app offers out of the box. Prices always come from CoinGecko for the
// mainnet asset; on devnet each one has a "devnet demo" mint that mirrors it so the
// payment can actually move. In mainnet mode any SPL mint can be priced (long tail).

export type Cluster = 'devnet' | 'mainnet'

export interface TokenInfo {
  symbol: string
  name: string
  coingeckoId: string
  mainnetMint: string
  decimals: number
  // Amount the devnet faucet hands out, in whole tokens.
  faucetAmount: number
  native?: boolean
}

export const USDC_MAINNET = 'EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v'
export const WSOL_MINT = 'So11111111111111111111111111111111111111112'

export const TOKENS: TokenInfo[] = [
  { symbol: 'USDC', name: 'USD Coin', coingeckoId: 'usd-coin', mainnetMint: USDC_MAINNET, decimals: 6, faucetAmount: 50 },
  { symbol: 'SKR', name: 'Seeker', coingeckoId: 'seeker', mainnetMint: 'SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3', decimals: 6, faucetAmount: 6_000 },
  { symbol: 'BONK', name: 'Bonk', coingeckoId: 'bonk', mainnetMint: 'DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263', decimals: 5, faucetAmount: 25_000_000 },
  { symbol: 'JUP', name: 'Jupiter', coingeckoId: 'jupiter-exchange-solana', mainnetMint: 'JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN', decimals: 6, faucetAmount: 250 },
  { symbol: 'SOL', name: 'Solana', coingeckoId: 'solana', mainnetMint: WSOL_MINT, decimals: 9, faucetAmount: 0, native: true },
]

export function tokenBySymbol(symbol: string): TokenInfo | undefined {
  return TOKENS.find((t) => t.symbol === symbol.toUpperCase())
}

// Devnet demo mints are created by scripts/setup-devnet.ts and passed in as a JSON var.
export type DevnetMints = Record<string, string>

export function parseDevnetMints(raw: string | undefined): DevnetMints {
  if (!raw) return {}
  return JSON.parse(raw) as DevnetMints
}

// Fiat currencies offered in the app. All are CoinGecko vs_currencies.
export const FIATS = ['czk', 'eur', 'usd', 'try', 'gbp', 'pln', 'huf', 'chf', 'sek', 'nok', 'dkk', 'jpy', 'inr', 'brl', 'ngn', 'php', 'vnd', 'idr', 'krw', 'aud', 'cad', 'mxn', 'zar']
