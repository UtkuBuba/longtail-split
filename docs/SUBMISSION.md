# Superteam Earn submission (draft)

Listing: https://superteam.fun/earn/listing/long-tail-seeker-mobile-apps-with-coingecko-data. Deadline: 15 Dec 2026, 23:59 UTC.

## 1. Public GitHub repository
`https://github.com/UtkuBuba/longtail-split`

## 2. Link to your installable APK
`https://github.com/UtkuBuba/longtail-split/releases/download/v1.0.0/longtail-split-1.0.0.apk`

## 3. Demo video (≤ 3 min)
`https://youtu.be/gzHPNg321ec`

## 4. Project name and one-line pitch
**Longtail Split.** Split the bill in your local currency. Friends tap your phone and pay with any token they hold, priced live by CoinGecko, and you receive USDC.

## 5. What role does Coingecko API play in your project?
CoinGecko data is the core of the payment: it decides how much each friend pays and whether they should pay with a given token at all.

- **`/simple/price` across 23 fiat currencies** converts a seat in CZK, EUR, TRY and so on to USDC, and then to the token the payer holds (USDC, SKR, BONK, JUP, SOL; any SPL mint in mainnet mode). It also shows what the host received in local currency.
- **On-chain pools (`/onchain/networks/solana/tokens/{mint}/pools`)** feed a liquidity check before every payment:
  - reserve depth across the top pools, the deepest pool, and 24h volume;
  - a constant-product estimate of price impact;
  - warnings for thin liquidity, low volume, high impact and volatility, and a hard block above 15 % impact.
  - On mainnet the same estimate sets the Jupiter slippage tolerance.
- **On-chain token info** prices long-tail mints that have no CoinGecko coin id.
- **`market_chart`** draws a 24h sparkline next to the quote.
- **`coins/markets`** supplies token logos.

Every price shown is attributed with the official CoinGecko logo and link. The key lives only in a Cloudflare Worker, which caches responses and HMAC-signs quotes with a 45 s expiry. The app never sees the key.

## 6. How does your app use Solana (Mobile Wallet Adapter or Seeker Connect)?
- **Seeker Connect / MWA:**
  - "Connect with Seeker", restored on relaunch.
  - Every payment is approved in the wallet with `signTransactions`, then submitted and confirmed by the app. `signAndSendTransactions` is the fallback.
- **One atomic transaction per seat:**
  - On devnet a CoinGecko-priced settlement desk takes the payer's token and sends the host exactly the seat's USDC. It also pays the fees, so judges need no SOL.
  - On mainnet the same endpoint builds a Jupiter ExactOut swap straight into the host's USDC account. It has been simulated against mainnet.
- **Solana Pay references** derived per seat. The host's phone finds each payment with `getSignaturesForAddress` and verifies the USDC credited.
- **Seeker features:**
  - SKR as a payment token.
  - A mainnet **Seeker Genesis Token** check run on the payer's phone, which shows "Seeker verified host" as an anti-scam signal.
  - NFC Host Card Emulation, so friends pay by tapping phones.
  - A release-signed APK ready for the dApp Store.

## 7. Team members' X handles
`@<your handle>`

## 8. Any feedback on building with Coingecko API? (optional)
- The on-chain pools endpoint is what made a real slippage warning possible: reserve and volume per pool, for any Solana mint, in one call. Exactly what a payment app needs.
- Keyless `api.coingecko.com` calls worked from a laptop but failed from the deployed Cloudflare Worker. A key is mandatory for server-side use; saying so in the error response would save builders time.
- A batch on-chain pools endpoint (several mints in one call) would cut latency for wallets that hold many tokens.
