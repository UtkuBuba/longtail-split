// Mainnet settlement: a Jupiter ExactOut swap that delivers exactly the seat's USDC into the
// host's USDC account, plus the Solana Pay reference and memo. The payer signs and pays fees.

import {
  AccountRole,
  address,
  appendTransactionMessageInstructions,
  compileTransaction,
  compressTransactionMessageUsingAddressLookupTables,
  createNoopSigner,
  createTransactionMessage,
  fetchAddressesForLookupTables,
  getBase64EncodedWireTransaction,
  pipe,
  setTransactionMessageFeePayer,
  setTransactionMessageLifetimeUsingBlockhash,
  type Address,
  type Instruction,
} from '@solana/kit'
import { getAddMemoInstruction } from '@solana-program/memo'
import { getTransferSolInstruction } from '@solana-program/system'
import { getCreateAssociatedTokenIdempotentInstruction } from '@solana-program/token'
import { ata, memoText, withReference, type Rpc } from './desk.ts'

const JUP = 'https://lite-api.jup.ag/swap/v1'

interface JupIx {
  programId: string
  accounts: { pubkey: string; isSigner: boolean; isWritable: boolean }[]
  data: string
}

export function fromJupIx(ix: JupIx): Instruction {
  const role = (a: JupIx['accounts'][number]) =>
    a.isSigner ? (a.isWritable ? AccountRole.WRITABLE_SIGNER : AccountRole.READONLY_SIGNER) : a.isWritable ? AccountRole.WRITABLE : AccountRole.READONLY
  return {
    programAddress: address(ix.programId),
    accounts: ix.accounts.map((a) => ({ address: address(a.pubkey), role: role(a) })),
    data: Uint8Array.from(atob(ix.data), (c) => c.charCodeAt(0)),
  }
}

export interface JupiterPayment {
  payer: Address
  host: Address
  reference: Address
  usdcMint: Address
  usdcRaw: bigint
  inputMint: Address
  slippageBps: number
  billId: string
  seat: number
}

export async function jupiterQuote(p: Pick<JupiterPayment, 'inputMint' | 'usdcMint' | 'usdcRaw' | 'slippageBps'>, fetchImpl: typeof fetch = fetch) {
  const q = new URLSearchParams({
    inputMint: p.inputMint,
    outputMint: p.usdcMint,
    amount: p.usdcRaw.toString(),
    swapMode: 'ExactOut',
    slippageBps: String(p.slippageBps),
  })
  const res = await fetchImpl(`${JUP}/quote?${q}`)
  if (!res.ok) throw new Error(`Jupiter quote ${res.status}: ${(await res.text()).slice(0, 200)}`)
  return (await res.json()) as { inAmount: string; outAmount: string; otherAmountThreshold: string; priceImpactPct: string }
}

export async function buildJupiterTransaction(rpc: Rpc, p: JupiterPayment, fetchImpl: typeof fetch = fetch): Promise<{ transaction: string; inAmount: string; maxInAmount: string }> {
  const quote = await jupiterQuote(p, fetchImpl)
  const hostUsdc = await ata(p.host, p.usdcMint)
  const res = await fetchImpl(`${JUP}/swap-instructions`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({
      quoteResponse: quote,
      userPublicKey: p.payer,
      destinationTokenAccount: hostUsdc,
      wrapAndUnwrapSol: true,
      dynamicComputeUnitLimit: true,
    }),
  })
  if (!res.ok) throw new Error(`Jupiter swap-instructions ${res.status}: ${(await res.text()).slice(0, 200)}`)
  const j = (await res.json()) as {
    computeBudgetInstructions?: JupIx[]
    setupInstructions?: JupIx[]
    swapInstruction: JupIx
    cleanupInstruction?: JupIx | null
    addressLookupTableAddresses?: string[]
  }

  const payer = createNoopSigner(p.payer)
  const ixs: Instruction[] = [
    ...(j.computeBudgetInstructions ?? []).map(fromJupIx),
    getCreateAssociatedTokenIdempotentInstruction({ payer, ata: hostUsdc, owner: p.host, mint: p.usdcMint }),
    ...(j.setupInstructions ?? []).map(fromJupIx),
    fromJupIx(j.swapInstruction),
    ...(j.cleanupInstruction ? [fromJupIx(j.cleanupInstruction)] : []),
    // Solana Pay reference on a zero-lamport self transfer, so the swap program never sees it.
    withReference(getTransferSolInstruction({ source: payer, destination: p.payer, amount: 0n }), p.reference),
    getAddMemoInstruction({ memo: memoText(p.billId, p.seat) }),
  ]

  const alts = (j.addressLookupTableAddresses ?? []).map((a) => address(a))
  const altMap = alts.length ? await fetchAddressesForLookupTables(alts, rpc) : {}
  const { value: blockhash } = await rpc.getLatestBlockhash({ commitment: 'confirmed' }).send()
  const message = pipe(
    createTransactionMessage({ version: 0 }),
    (m) => setTransactionMessageFeePayer(p.payer, m),
    (m) => setTransactionMessageLifetimeUsingBlockhash(blockhash, m),
    (m) => appendTransactionMessageInstructions(ixs, m),
    (m) => compressTransactionMessageUsingAddressLookupTables(m, altMap),
  )
  return { transaction: getBase64EncodedWireTransaction(compileTransaction(message)), inAmount: quote.inAmount, maxInAmount: quote.otherAmountThreshold }
}
