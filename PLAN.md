# Longtail Split: plan and decisions

Track: Superteam × CoinGecko "Long Tail", Seeker Mobile Apps. Deadline 15 Dec 2026 23:59 UTC; target done 14 Dec.

## Product in one line

Split a restaurant bill in your local currency, and each friend pays their seat by tapping phones (NFC) or scanning a QR code, with whatever token they hold. CoinGecko live prices turn the fiat amount into the token amount and warn about thin liquidity. The host receives USDC.

## Decisions

### 1. Cluster: devnet by default; mainnet path in the code

- Judges must be able to run it for free with the Fake Wallet, so the APK ships on **devnet**.
- Prices are always **real mainnet CoinGecko data**: CZK/EUR/TRY rates, token prices, pool liquidity and 24h change. Only the money moves on devnet.
- Mainnet mode (a build flag, `CLUSTER=mainnet`) routes payments through Jupiter `ExactOut` swaps, so the host's USDC account receives exactly the share. The proxy builds that transaction. We test it by building and simulating it against mainnet, without signing.

### 2. How "any token → host receives USDC" works on devnet

Jupiter and real DEX liquidity are mainnet-only. On devnet we run a **settlement desk**, a market maker priced by CoinGecko:

- The proxy holds a devnet-only keypair (the desk). It has inventory of devnet demo mints that mirror real tokens: dUSDC, dSKR, dBONK, dJUP. Every mint is labelled "devnet demo".
- Payment is one atomic transaction, built by the proxy and partially signed by the desk:
  1. The payer sends X of token T to the desk. X is the CoinGecko price plus the quoted slippage buffer.
  2. The desk sends exactly the share in dUSDC to the host's associated token account, creating it idempotently.
  3. A Solana Pay `reference` key and a memo identify the seat.
  4. The desk is the fee payer, so judges need no devnet SOL.
- The payer's wallet signs it through Mobile Wallet Adapter / Seeker Connect (`signAndSendTransactions`).
- If either leg fails, nothing moves. This is the same shape as a mainnet RFQ fill, and it is honest: the README says it is a devnet desk, not a DEX.
- A devnet **faucet** endpoint gives a new wallet demo tokens (rate-limited per wallet), so a judge can pay with SKR, BONK or JUP within a minute of installing.

### Changes after building (07.12)

- **No convenience fee.**
  - A fee on mainnet would need a separate fee account per input mint in the Jupiter route. A fee that only exists on devnet would be fake.
  - The SGT perk is the "Seeker verified host" badge, which is an anti-scam trust signal, plus a Seeker badge on your own wallet. SKR is a first-class payment token.
- **SGT check runs on the payer's phone** against `api.mainnet-beta.solana.com`.
  - Free public RPCs that accept Cloudflare egress refuse the indexed `getTokenAccountsByOwner` call without a token.
  - Checking the host's address on the payer's own phone is also more trust-minimised. The proxy endpoint stays as a fallback when `MAINNET_RPC_URL` is set.
- **No RPC on the Worker's payment path.**
  - `api.*.solana.com` block Cloudflare Workers. The phone sends a recent blockhash; the Worker builds the transaction and signs as the desk. The phone submits.
  - The faucet works the same way: the desk fully signs, the phone submits.
- **Wallet signs, app submits.** The Fake Wallet's own submission failed with "Blockhash not found" because its preflight commitment differed. `signTransactions` with our own submission is robust; `signAndSendTransactions` is the fallback.
- **One-device sample bill** (devnet). Most judges have one phone or emulator. They pay a sample bill hosted by a receive-only demo address, then open that bill's host view.
- **Worker URL:** https://longtail-split-proxy.ahmetutkubayri.workers.dev

### 3. Proxy: Cloudflare Workers (user's free account), TypeScript + Hono

- CoinGecko key as a Worker secret. It is never in the APK or the repo. Keyless fallback for local development: CoinGecko public `simple/price` and GeckoTerminal public onchain endpoints (same CoinGecko data).
- Endpoints:
  - `GET /v1/tokens`
  - `GET /v1/prices?fiat=`
  - `POST /v1/quote`: fiat → USDC → token amount, liquidity, impact, warnings, signed quote with a 45 s expiry.
  - `POST /v1/pay-tx`: Solana Pay transaction-request style.
  - `POST /v1/faucet`
  - `GET /v1/seeker?address=`: Seeker Genesis Token check on mainnet.
  - `GET /v1/chart?token=`
- Quotes are HMAC-signed and stateless. Caches use the Workers Cache API. Faucet rate limits use KV.
- The user's VPS is not used (decided 07.12): its IP would end up in a public repo and APK.

## App (Kotlin + Jetpack Compose, from the `kotlin-compose-minimal` template with Seeker Connect)

- **Host:**
  - Create a bill: title, currency (CZK default, EUR, TRY, USD, …), total, then an equal or custom split into seats.
  - Pick the settlement token (USDC; SKR on mainnet).
  - The bill is shown as a QR code and broadcast over NFC with Android HCE (a Type 4 NDEF tag carrying a `longtailsplit://` URI).
  - Live seat status: the app watches each seat's reference key on-chain and checks the USDC delta to the host.
- **Friend:**
  - Tap the host's phone (NFC opens the app directly through `NDEF_DISCOVERED`), or scan the QR code, or open a shared link.
  - Pick a seat and a token from the wallet's balances. See the CoinGecko price, 24h change, sparkline, pool liquidity, and an estimated price impact with warnings.
  - Pay. One wallet approval through MWA.
- **History:** every bill hosted or paid, with seat status and Solana Explorer links. Stored locally.
- **Seeker extras:**
  - Pay with SKR.
  - The Seeker Genesis Token check, run on the phone against mainnet:
    - A "Seeker verified host" badge on the pay screen. This is an anti-scam trust signal; the address that holds the SGT is the address the payment goes to, so the badge cannot be borrowed.
    - A Seeker badge on your own wallet.
  - "Connect with Seeker" button (Seeker Connect).
- **Attribution:** "Price data by CoinGecko" with the logo and a link, wherever a price is shown.

### Payload (QR / NFC / link)

`longtailsplit://bill/<base64url(JSON)>`

- Fields:
  - `v`, `id` (16-byte bill seed), `host`, `settle` mint, `fiat`, `title`
  - `seats[]`: name, fiat amount
  - `ts`
- Seat reference = `sha256("longtail-split" | id | seat index)`, used as a Solana Pay reference account. References are derived, not carried, so the QR stays small.

## Tests

- JVM unit tests (app): split math (rounding remainder distribution, custom shares), fiat → token conversion, impact and warning thresholds, payload encode/decode, reference derivation.
- Proxy tests (vitest): quote math, quote signature and expiry, transaction layout (desk legs, reference, fee payer), the Jupiter mainnet build simulated against mainnet.
- End to end on the emulator: Fake Wallet connect, faucet, pay a seat, host sees it settle.

## Demo constraints (honest)

- An emulator has no NFC. The demo shows QR and link on two emulators. NFC needs two physical Android phones; the code path exists and is described.
- SGT exists only on mainnet. A Fake Wallet shows "not a Seeker", and the fee is waived when paying in SKR.

## User actions

- CoinGecko access form by 12 Dec 23:59 UTC: https://tally.so/r/4arjxO
- Superteam Earn account; submission under the user's account. The form asks for X handles.
- Cloudflare account (free) for the Worker; set the secret with `wrangler secret put COINGECKO_API_KEY`.
- Publish the GitHub repo and create the release with the APK.

## Schedule

- 07.12:
  - Scaffold; MWA connect/sign on the emulator.
  - Core logic and tests.
  - Proxy running locally.
- 08–09.12: desk, faucet, payment transaction, host verification, QR flow end to end.
- 10–11.12: NFC HCE, Seeker features, history, UI polish.
- 12.12: deploy the Worker with the real key, release APK, README.
- 13.12: demo recording, submission text.
- 14.12: buffer.
