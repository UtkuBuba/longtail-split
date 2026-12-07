// End-to-end check of the devnet payment path without a phone:
// faucet -> quote -> pay-tx -> payer signs (like the wallet would) -> submit -> host got USDC,
// and the payment is findable by its Solana Pay reference.
//   PROXY=http://localhost:8787 node --experimental-strip-types scripts/e2e-devnet.ts [SKR|BONK|JUP|USDC]

import { createHash } from 'node:crypto'
import {
  address,
  createSolanaRpc,
  generateKeyPair,
  generateKeyPairSigner,
  getAddressDecoder,
  getBase64EncodedWireTransaction,
  getBase64Encoder,
  getSignatureFromTransaction,
  getTransactionDecoder,
  partiallySignTransaction,
  getAddressFromPublicKey,
} from '@solana/kit'
import { findAssociatedTokenPda, TOKEN_PROGRAM_ADDRESS } from '@solana-program/token'

const PROXY = process.env.PROXY ?? 'http://localhost:8787'
const rpc = createSolanaRpc(process.env.DEVNET_RPC_URL ?? 'https://api.devnet.solana.com')
const symbol = (process.argv[2] ?? 'SKR').toUpperCase()

async function post<T>(path: string, body: unknown): Promise<T> {
  const r = await fetch(`${PROXY}${path}`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) })
  const j = (await r.json()) as T & { error?: string }
  if (!r.ok) throw new Error(`${path} ${r.status}: ${j.error}`)
  return j
}

async function confirm(sig: string) {
  for (let i = 0; i < 60; i++) {
    const { value } = await rpc.getSignatureStatuses([sig as never]).send()
    if (value[0]?.err) throw new Error(`tx failed ${JSON.stringify(value[0].err)}`)
    if (value[0]?.confirmationStatus === 'confirmed' || value[0]?.confirmationStatus === 'finalized') return
    await new Promise((r) => setTimeout(r, 1000))
  }
  throw new Error('not confirmed')
}

// Same derivation as the app: sha256("longtail-split" | billId | seat) -> 32-byte reference key.
export function seatReference(billId: string, seat: number): string {
  const h = createHash('sha256').update('longtail-split').update(billId).update(Uint8Array.of(seat)).digest()
  return getAddressDecoder().decode(h)
}

async function main() {
  const payerKeys = await generateKeyPair()
  const payer = await getAddressFromPublicKey(payerKeys.publicKey)
  const host = (await generateKeyPairSigner()).address
  const billId = 'e2e' + Date.now().toString(36)
  const seat = 1
  const reference = seatReference(billId, seat)
  console.log({ payer, host, billId, reference })

  // Like the app: fetch the blockhash ourselves, let the proxy sign, submit ourselves.
  const bh = async () => (await rpc.getLatestBlockhash({ commitment: 'confirmed' }).send()).value.blockhash
  const f = await post<{ signature: string; transaction: string }>('/v1/faucet', { account: payer, blockhash: await bh() })
  await rpc.sendTransaction(f.transaction as never, { encoding: 'base64' }).send()
  await confirm(f.signature)
  console.log('faucet ok', f.signature)

  const { quote, quoteToken } = await post<{ quote: Record<string, unknown>; quoteToken: string }>('/v1/quote', {
    fiat: 'czk', fiatAmount: 300, token: symbol, payer, host, reference, billId, seat,
  })
  console.log('quote', { symbol: quote.symbol, usdc: quote.usdcAmount, pay: quote.tokenAmount, impact: quote.priceImpactPct, warnings: quote.warnings })

  const { transaction, feePayer } = await post<{ transaction: string; feePayer: string }>('/v1/pay-tx', { account: payer, quoteToken, blockhash: await bh() })
  const tx = getTransactionDecoder().decode(getBase64Encoder().encode(transaction))
  const signed = await partiallySignTransaction([payerKeys], tx)
  const sig = getSignatureFromTransaction(signed)
  await rpc.sendTransaction(getBase64EncodedWireTransaction(signed), { encoding: 'base64' }).send()
  await confirm(sig)
  console.log('payment ok', sig, 'fee payer', feePayer)

  const usdcMint = (await (await fetch(`${PROXY}/v1/config`)).json() as { usdcMint: string }).usdcMint
  const [hostAta] = await findAssociatedTokenPda({ owner: host, mint: address(usdcMint), tokenProgram: TOKEN_PROGRAM_ADDRESS })
  const bal = await rpc.getTokenAccountBalance(hostAta).send()
  const found = await rpc.getSignaturesForAddress(address(reference), { commitment: 'confirmed' }).send()
  console.log('host USDC', bal.value.uiAmountString, 'expected', quote.usdcAmount, '| reference finds', found.map((s) => s.signature))
  if (bal.value.amount !== String(quote.usdcRaw)) throw new Error('host received wrong amount')
  if (!found.some((s) => s.signature === sig)) throw new Error('reference lookup failed')
  console.log('E2E PASS')
}

main().catch((e) => {
  console.error(e)
  process.exit(1)
})
