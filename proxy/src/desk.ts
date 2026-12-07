// Devnet settlement desk: a market maker priced by CoinGecko.
//
// One atomic transaction per seat:
//   1. create the host's USDC account if needed (desk pays rent)
//   2. payer -> desk : the quoted amount of the payer's token
//   3. desk  -> host : exactly the seat's USDC, carrying the Solana Pay reference key
//   4. memo           : longtail-split:<bill>:<seat>
// The desk is the fee payer and signs first; the payer's wallet adds its signature via
// Mobile Wallet Adapter and submits. If any leg fails, nothing moves.

import {
  AccountRole,
  address,
  appendTransactionMessageInstructions,
  createKeyPairSignerFromBytes,
  createNoopSigner,
  createSolanaRpc,
  createTransactionMessage,
  getBase64EncodedWireTransaction,
  getSignatureFromTransaction,
  partiallySignTransactionMessageWithSigners,
  pipe,
  setTransactionMessageFeePayerSigner,
  setTransactionMessageLifetimeUsingBlockhash,
  signTransactionMessageWithSigners,
  isBlockhash,
  type Address,
  type Blockhash,
  type Instruction,
  type KeyPairSigner,
} from '@solana/kit'
import { getAddMemoInstruction } from '@solana-program/memo'
import { getTransferSolInstruction } from '@solana-program/system'
import {
  findAssociatedTokenPda,
  getCreateAssociatedTokenIdempotentInstruction,
  getMintToCheckedInstruction,
  getTransferCheckedInstruction,
  TOKEN_PROGRAM_ADDRESS,
} from '@solana-program/token'

export type Rpc = ReturnType<typeof createSolanaRpc>

export async function deskSignerFromSecret(secret: string): Promise<KeyPairSigner> {
  const bytes = Uint8Array.from(JSON.parse(secret) as number[])
  if (bytes.length !== 64) throw new Error('DESK_SECRET_KEY must be a 64-byte JSON array')
  return createKeyPairSignerFromBytes(bytes)
}

export async function ata(owner: Address, mint: Address): Promise<Address> {
  const [pda] = await findAssociatedTokenPda({ owner, mint, tokenProgram: TOKEN_PROGRAM_ADDRESS })
  return pda
}

export function withReference(ix: Instruction, reference: Address): Instruction {
  return { ...ix, accounts: [...(ix.accounts ?? []), { address: reference, role: AccountRole.READONLY }] }
}

export function memoText(billId: string, seat: number): string {
  return `longtail-split:${billId}:${seat}`
}

export interface DeskPayment {
  payer: Address
  host: Address
  reference: Address
  usdcMint: Address
  usdcRaw: bigint
  // null = native SOL
  payMint: Address | null
  payRaw: bigint
  payDecimals: number
  billId: string
  seat: number
}

export async function buildDeskInstructions(desk: KeyPairSigner, p: DeskPayment): Promise<Instruction[]> {
  const payerSigner = createNoopSigner(p.payer)
  const hostUsdc = await ata(p.host, p.usdcMint)
  const deskUsdc = await ata(desk.address, p.usdcMint)
  const ixs: Instruction[] = [
    getCreateAssociatedTokenIdempotentInstruction({ payer: desk, ata: hostUsdc, owner: p.host, mint: p.usdcMint }),
  ]

  if (p.payMint === null) {
    ixs.push(getTransferSolInstruction({ source: payerSigner, destination: desk.address, amount: p.payRaw }))
  } else if (p.payMint !== p.usdcMint) {
    ixs.push(
      getTransferCheckedInstruction({
        source: await ata(p.payer, p.payMint),
        mint: p.payMint,
        destination: await ata(desk.address, p.payMint),
        authority: payerSigner,
        amount: p.payRaw,
        decimals: p.payDecimals,
      }),
    )
  }

  if (p.payMint === p.usdcMint) {
    // Paying in USDC: straight transfer payer -> host, no desk leg needed.
    ixs.push(
      withReference(
        getTransferCheckedInstruction({
          source: await ata(p.payer, p.usdcMint),
          mint: p.usdcMint,
          destination: hostUsdc,
          authority: payerSigner,
          amount: p.usdcRaw,
          decimals: 6,
        }),
        p.reference,
      ),
    )
  } else {
    ixs.push(
      withReference(
        getTransferCheckedInstruction({
          source: deskUsdc,
          mint: p.usdcMint,
          destination: hostUsdc,
          authority: desk,
          amount: p.usdcRaw,
          decimals: 6,
        }),
        p.reference,
      ),
    )
  }
  ixs.push(getAddMemoInstruction({ memo: memoText(p.billId, p.seat) }))
  return ixs
}

export type Lifetime = { blockhash: Blockhash; lastValidBlockHeight: bigint }

// The phone passes a recent blockhash it fetched itself: public RPCs block or throttle
// Cloudflare's shared egress IPs, so the Worker avoids RPC on the payment path.
export async function lifetime(rpc: Rpc | null, clientBlockhash?: string | null): Promise<Lifetime> {
  if (clientBlockhash) {
    if (!isBlockhash(clientBlockhash)) throw new Error('bad blockhash')
    return { blockhash: clientBlockhash as Blockhash, lastValidBlockHeight: 0n }
  }
  if (!rpc) throw new Error('no blockhash and no rpc')
  const { value } = await rpc.getLatestBlockhash({ commitment: 'confirmed' }).send()
  return value
}

export async function buildDeskTransaction(blockhash: Lifetime, desk: KeyPairSigner, p: DeskPayment): Promise<string> {
  const ixs = await buildDeskInstructions(desk, p)
  const message = pipe(
    createTransactionMessage({ version: 'legacy' }),
    (m) => setTransactionMessageFeePayerSigner(desk, m),
    (m) => setTransactionMessageLifetimeUsingBlockhash(blockhash, m),
    (m) => appendTransactionMessageInstructions(ixs, m),
  )
  const tx = await partiallySignTransactionMessageWithSigners(message)
  return getBase64EncodedWireTransaction(tx)
}

export interface FaucetGrant {
  mint: Address
  raw: bigint
  decimals: number
}

// Mints demo tokens straight to the user's token accounts. Desk is the mint authority and
// fee payer; the transaction is fully signed and either returned for the phone to submit or
// sent here when an RPC is given.
export async function buildFaucetTransaction(blockhash: Lifetime, desk: KeyPairSigner, owner: Address, grants: FaucetGrant[]) {
  const ixs: Instruction[] = []
  for (const g of grants) {
    const dest = await ata(owner, g.mint)
    ixs.push(getCreateAssociatedTokenIdempotentInstruction({ payer: desk, ata: dest, owner, mint: g.mint }))
    ixs.push(getMintToCheckedInstruction({ mint: g.mint, token: dest, mintAuthority: desk, amount: g.raw, decimals: g.decimals }))
  }
  const message = pipe(
    createTransactionMessage({ version: 'legacy' }),
    (m) => setTransactionMessageFeePayerSigner(desk, m),
    (m) => setTransactionMessageLifetimeUsingBlockhash(blockhash, m),
    (m) => appendTransactionMessageInstructions(ixs, m),
  )
  const tx = await signTransactionMessageWithSigners(message)
  return { transaction: getBase64EncodedWireTransaction(tx), signature: getSignatureFromTransaction(tx) as string }
}

export { address }
