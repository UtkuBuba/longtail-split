<p align="center"><img src="docs/icon-512.png" width="96" alt="Longtail Split icon"></p>

# Longtail Split

**Split the bill in your own currency. Friends tap your phone and pay with whatever token they hold. You receive USDC.**

A native Android app for Solana Seeker, built for the Superteam × CoinGecko *Long Tail* hackathon (Seeker Mobile Apps track).

- **APK:** [longtail-split-1.0.0.apk](https://github.com/UtkuBuba/longtail-split/releases/download/v1.0.0/longtail-split-1.0.0.apk) (all releases: [Releases](https://github.com/UtkuBuba/longtail-split/releases))
- **Demo video (2:55):** https://youtu.be/gzHPNg321ec

| Home | Host: show QR / tap | Friend: live quote | Host sees it settle |
|---|---|---|---|
| ![](docs/screenshots/home.png) | ![](docs/screenshots/host.png) | ![](docs/screenshots/pay.png) | ![](docs/screenshots/settled.png) |

## The problem

Five friends at a restaurant in Prague. The bill is 1,200 Kč. One pays by card, and now four people owe them 300 Kč each. Some hold USDC, one holds SKR, another only BONK. Today that means a currency calculator, a swap, copying an address, and "did you send it?".

## What Longtail Split does

1. **The host** types the total in CZK, EUR, TRY or any of 23 currencies, adds a tip and splits equally or by what each person had. The phone shows a QR code and also acts as an NFC tag.
2. **A friend** taps the host's phone (NFC) or scans the QR code. Their phone opens the bill, they pick their seat, and they pick a token from their wallet. CoinGecko prices it live: how many SKR make 300 Kč, how deep the token's liquidity is, the estimated price impact, and warnings for thin or volatile markets.
3. **One wallet approval** through Mobile Wallet Adapter / Seeker Connect. The host receives exactly the seat's amount in USDC, whatever token was paid.
4. **The host's screen updates by itself.** Every seat has its own Solana Pay reference key, and the host's phone finds each payment on-chain, with the USDC received and the token used. History is kept on the phone.

It only makes sense on a phone: tapping phones (NFC Host Card Emulation), the camera, and a wallet in your pocket.

## Try it as a judge (about 3 minutes, one phone or emulator)

1. Install the **Fake Wallet** (`fakewallet-v1-release.apk` from [mobile-wallet-adapter releases](https://github.com/solana-mobile/mobile-wallet-adapter/releases)) and **Longtail Split** (APK above). Any Android 8+ device or emulator works.
2. Open Longtail Split → **Connect with Seeker** → approve in Fake Wallet.
3. Tap **Get devnet demo tokens**. You get devnet USDC, SKR, BONK and JUP. **No devnet SOL is needed**: the app's settlement desk pays the fees. This matters because the devnet RPC faucet is closed.
4. Tap **Only one phone? Pay a sample bill** → pick a token (try SKR) → read the live CoinGecko quote → **Pay** → approve in Fake Wallet.
5. On the receipt, tap **See the host's screen** to watch the seat turn green with the USDC received.

With two devices: on phone A tap **Split a bill**, enter an amount and tap **Create bill**. On phone B tap **Pay a friend** and scan the QR code, or tap the phones together if both have NFC.

## How CoinGecko API is used

CoinGecko data drives every number a payer sees. Every screen that shows it carries CoinGecko attribution with the official logo, linked per the [attribution guide](https://brand.coingecko.com/resources/attribution-guide).

| What | Endpoint | Where it shows |
|---|---|---|
| Fiat → USDC → token conversion in 23 local currencies | `/simple/price` (`vs_currencies=czk,usd…`, `include_24hr_change`) | Quote, home price list, host's received value |
| Liquidity and slippage check per token | `/onchain/networks/solana/tokens/{mint}/pools` | Quote: DEX liquidity, deepest pool, 24h volume, estimated price impact, warnings |
| Long-tail tokens (mainnet mode): price any SPL mint the payer holds | `/onchain/networks/solana/tokens/{mint}` | Quote |
| 24h price sparkline | `/coins/{id}/market_chart` | Quote |
| Token logos | `/coins/markets` | Token picker |

The quote turns this data into decisions:

- It estimates price impact from pool reserves with a constant-product model.
- It warns on **thin liquidity** (< $100k in the top pools), **low volume**, **high impact** (≥ 1 %, danger ≥ 5 %) and **volatility** (≥ 10 % in 24h).
- It **blocks** payment when impact would exceed 15 %.
- It sets the mainnet slippage tolerance from the same estimate.

The logic is unit-tested in [`proxy/src/quote.ts`](proxy/src/quote.ts) and [`proxy/test/quote.test.ts`](proxy/test/quote.test.ts).

**The API key is never in the app.** The app calls a small Cloudflare Worker ([`proxy/`](proxy/)). The Worker holds the key as a secret, caches responses, and signs every quote (HMAC, 45 s expiry) so a payment can only be built from a quote it issued.

## How Solana Mobile is used

- **Seeker Connect / Mobile Wallet Adapter** (`com.solanamobile:seeker-connect`):
  - "Connect with Seeker" authorization, restored on relaunch.
  - Every payment is approved in the wallet (`signTransactions`). The app submits and confirms it itself; wallets without `sign_transactions` fall back to `signAndSendTransactions`.
- **SKR** is a first-class payment token, priced by CoinGecko with its real pool liquidity (~$0.9M).
- **Seeker Genesis Token:**
  - The payer's phone checks on mainnet whether the bill's host holds an SGT. It uses the same rule as `@solana-mobile/skr-genesis-token`: the TokenGroupMember group and the MetadataPointer must both be the SGT group mint.
  - If they do, the phone shows **"Seeker verified host"**: payments go to a verified Seeker owner, which protects against scam QR codes.
  - The badge cannot be borrowed, because the payment goes to the same address that holds the SGT.
  - The check is tested against a real mainnet SGT fixture.
  - Your own wallet shows a Seeker badge too.
- **NFC Host Card Emulation:** the host's phone emulates an NFC Forum Type 4 tag carrying the bill link. Any Android phone reads it and Android opens Longtail Split on the bill (`NDEF_DISCOVERED`). The APDU handling is unit-tested.
- **Solana Pay references:**
  - Each seat's reference key is `sha256("longtail-split" | billId | seat)`. It is derived on both phones, so the QR code stays small and no server stores bills.
  - The host finds payments with `getSignaturesForAddress(reference)` and verifies the USDC credited in the transaction.
- **dApp Store ready:** a release-signed APK, adaptive icon and wallet identity (name, https URI, icon).

## Architecture

```
 Friend's phone                         Cloudflare Worker (proxy/)                    CoinGecko API
 ───────────────                        ─────────────────────────                     ─────────────
 scan QR / NFC tap ──► bill link        /v1/prices  /v1/chart  /v1/liquidity ───────► simple/price, market_chart,
 pick seat + token ──► /v1/quote ─────► compute quote + warnings, HMAC-sign ────────► onchain pools / token
 recent blockhash ──► /v1/pay-tx ─────► build tx, desk partially signs (devnet)
 Seeker Connect: wallet signs ◄──────── or Jupiter ExactOut swap tx (mainnet)
 submit + confirm on Solana

 Host's phone: QR + NFC (HCE) ── watches each seat's reference on-chain ── USDC received ✓
```

### Devnet today, mainnet path in the code

Judges need to run this for free, so the APK runs on **devnet with real mainnet CoinGecko prices**. DEX liquidity does not exist on devnet, so "pay with any token, host receives USDC" works like this:

- **Devnet (shipping): a settlement desk priced by CoinGecko.**
  - One atomic transaction does all of it:
    - payer → desk: the quoted amount of their token (mid price + estimated impact);
    - desk → host: exactly the seat's USDC, carrying the seat's reference;
    - a memo.
  - The desk is the fee payer and signs first. The payer's wallet adds its signature.
  - If either leg fails, nothing moves.
  - The demo mints (USDC, SKR, BONK, JUP) are devnet copies with no value, labelled as such.
- **Mainnet (implemented, simulated): Jupiter `ExactOut`.**
  - The same endpoint builds a v0 transaction: a Jupiter swap whose output goes straight into the host's USDC account, the host's account created idempotently, the reference on a zero-lamport self-transfer, and a memo.
  - The payer pays the fees.
  - [`proxy/scripts/simulate-mainnet.ts`](proxy/scripts/simulate-mainnet.ts) builds this transaction for a funded public wallet and simulates it against mainnet. Nothing is signed or sent. It passes: SOL → exactly 13.303770 USDC to a fresh host account.
- Building mainnet mode: `CLUSTER=mainnet` on the Worker, `-Pcluster=mainnet` for the app.

### Things we learned (and worked around)

- `api.devnet.solana.com` / `api.mainnet-beta.solana.com` reject requests from Cloudflare Workers. The phone fetches the blockhash and submits; the Worker only builds and signs.
- The public devnet RPC faucet is closed. The desk pays fees, and the faucet mints demo tokens instead of asking judges for SOL.
- The Fake Wallet's own submission uses a commitment that may not see a fresh blockhash. The app therefore asks the wallet to sign and submits itself.

## Repository

```
app/      Kotlin + Jetpack Compose Android app (from `npx solana-mobile create`, kotlin-compose-minimal template)
  core/   split math, bill payload, seat references, settlement parsing, SGT check, NFC Type 4 tag (pure Kotlin, unit-tested)
  data/   proxy client, Solana JSON-RPC, local history
  nfc/    Host Card Emulation service
  ui/     Compose screens
proxy/    Cloudflare Worker (TypeScript, Hono, @solana/kit): CoinGecko proxy, quotes, devnet desk, faucet, Jupiter mainnet path
docs/     icon, screenshots, demo script
PLAN.md   design decisions
```

## Build and run it yourself

**Proxy:**

```bash
cd proxy
npm install
cp .dev.vars.example .dev.vars              # add your CoinGecko key; QUOTE_SECRET = any 32+ chars
npm run setup:devnet                         # creates the desk keypair + devnet demo mints (needs ~0.1 devnet SOL on the desk)
npm test                                     # quote math, quote signing, transaction layout
npm run dev                                  # http://localhost:8788
PROXY=http://localhost:8788 node --experimental-strip-types scripts/e2e-devnet.ts SKR   # faucet → quote → pay → host got USDC
```

**Deploy the proxy:**

```bash
npx wrangler secret put COINGECKO_API_KEY
npx wrangler secret put QUOTE_SECRET
npx wrangler secret put DESK_SECRET_KEY
npx wrangler deploy
```

**App** (JDK 21, Android SDK 37):

```bash
./gradlew :app:testDebugUnitTest                                    # split math, payload, references, settlement, SGT, NFC tag
./gradlew :app:assembleDebug -PproxyUrl=http://10.0.2.2:8788        # emulator against the local proxy
./gradlew :app:assembleRelease -PproxyUrl=https://<your-worker>.workers.dev
```

Release signing reads `../keys/keystore.properties`, which is outside the repo; you can override it with `LONGTAIL_KEYSTORE_PROPS`.

## Built during the hackathon

Everything here was written from 1 December 2026 onward, starting from the official `kotlin-compose-minimal` template (`npx solana-mobile@latest create`).

## License

MIT
