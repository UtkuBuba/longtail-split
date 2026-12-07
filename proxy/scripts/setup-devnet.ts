// One-time devnet setup for the settlement desk.
//   node --experimental-strip-types scripts/setup-devnet.ts
// Creates (or reuses) the desk keypair, the devnet demo mints that mirror USDC/SKR/BONK/JUP,
// the desk's token accounts and its USDC inventory. Writes .dev.vars and devnet-mints.json.
// Devnet only: nothing here has value.

import { generateKeyPairSync, randomBytes } from 'node:crypto'
import { existsSync, readFileSync, writeFileSync } from 'node:fs'
import {
  address,
  appendTransactionMessageInstructions,
  createKeyPairSignerFromBytes,
  createSolanaRpc,
  createTransactionMessage,
  generateKeyPairSigner,
  getBase64EncodedWireTransaction,
  getSignatureFromTransaction,
  lamports,
  pipe,
  setTransactionMessageFeePayerSigner,
  setTransactionMessageLifetimeUsingBlockhash,
  signTransactionMessageWithSigners,
  type Instruction,
  type KeyPairSigner,
} from '@solana/kit'
import { getCreateAccountInstruction } from '@solana-program/system'
import {
  findAssociatedTokenPda,
  getCreateAssociatedTokenIdempotentInstruction,
  getInitializeMint2Instruction,
  getMintSize,
  getMintToCheckedInstruction,
  TOKEN_PROGRAM_ADDRESS,
} from '@solana-program/token'
import { TOKENS } from '../src/tokens.ts'

const RPC_URL = process.env.DEVNET_RPC_URL ?? 'https://api.devnet.solana.com'
const rpc = createSolanaRpc(RPC_URL)
const KEYFILE = 'desk-keypair.json'
const MINTFILE = 'devnet-mints.json'
const USDC_INVENTORY = 1_000_000_000n * 10n ** 6n

function newKeypairBytes(): number[] {
  const { privateKey, publicKey } = generateKeyPairSync('ed25519')
  const priv = privateKey.export({ format: 'der', type: 'pkcs8' }).subarray(-32)
  const pub = publicKey.export({ format: 'der', type: 'spki' }).subarray(-32)
  return [...priv, ...pub]
}

async function send(payer: KeyPairSigner, ixs: Instruction[], label: string) {
  const { value: blockhash } = await rpc.getLatestBlockhash({ commitment: 'confirmed' }).send()
  const msg = pipe(
    createTransactionMessage({ version: 'legacy' }),
    (m) => setTransactionMessageFeePayerSigner(payer, m),
    (m) => setTransactionMessageLifetimeUsingBlockhash(blockhash, m),
    (m) => appendTransactionMessageInstructions(ixs, m),
  )
  const tx = await signTransactionMessageWithSigners(msg)
  const sig = getSignatureFromTransaction(tx)
  await rpc.sendTransaction(getBase64EncodedWireTransaction(tx), { encoding: 'base64' }).send()
  for (let i = 0; i < 60; i++) {
    const { value } = await rpc.getSignatureStatuses([sig]).send()
    const s = value[0]
    if (s?.err) throw new Error(`${label} failed: ${JSON.stringify(s.err)}`)
    if (s?.confirmationStatus === 'confirmed' || s?.confirmationStatus === 'finalized') {
      console.log(`  ${label}: ${sig}`)
      return sig
    }
    await new Promise((r) => setTimeout(r, 1000))
  }
  throw new Error(`${label} not confirmed`)
}

async function main() {
  if (!existsSync(KEYFILE)) writeFileSync(KEYFILE, JSON.stringify(newKeypairBytes()), { mode: 0o600 })
  const deskBytes = JSON.parse(readFileSync(KEYFILE, 'utf8')) as number[]
  const desk = await createKeyPairSignerFromBytes(Uint8Array.from(deskBytes))
  console.log('desk:', desk.address)

  let { value: bal } = await rpc.getBalance(desk.address).send()
  if (bal < 1_000_000_000n) {
    try {
      const sig = await rpc.requestAirdrop(desk.address, lamports(2_000_000_000n)).send()
      console.log('  airdrop requested', sig)
      await new Promise((r) => setTimeout(r, 15000))
      bal = (await rpc.getBalance(desk.address).send()).value
    } catch (e) {
      console.log(`  airdrop failed (${(e as Error).message}). Fund ${desk.address} at https://faucet.solana.com and re-run.`)
    }
  }
  console.log('  balance', Number(bal) / 1e9, 'SOL')
  if (bal < 50_000_000n) throw new Error('desk needs devnet SOL')

  const mints: Record<string, string> = existsSync(MINTFILE) ? JSON.parse(readFileSync(MINTFILE, 'utf8')) : {}
  const space = BigInt(getMintSize())
  const rent = await rpc.getMinimumBalanceForRentExemption(space).send()
  for (const t of TOKENS.filter((t) => !t.native)) {
    if (mints[t.symbol]) continue
    const mint = await generateKeyPairSigner()
    await send(
      desk,
      [
        getCreateAccountInstruction({ payer: desk, newAccount: mint, lamports: rent, space, programAddress: TOKEN_PROGRAM_ADDRESS }),
        getInitializeMint2Instruction({ mint: mint.address, decimals: t.decimals, mintAuthority: desk.address }),
      ],
      `mint d${t.symbol}`,
    )
    mints[t.symbol] = mint.address
    writeFileSync(MINTFILE, JSON.stringify(mints, null, 2))
  }

  // Desk token accounts for every demo mint (so payers can send to it) + USDC inventory.
  const ixs: Instruction[] = []
  for (const [sym, m] of Object.entries(mints)) {
    const [deskAta] = await findAssociatedTokenPda({ owner: desk.address, mint: address(m), tokenProgram: TOKEN_PROGRAM_ADDRESS })
    ixs.push(getCreateAssociatedTokenIdempotentInstruction({ payer: desk, ata: deskAta, owner: desk.address, mint: address(m) }))
    if (sym === 'USDC') {
      const { value } = await rpc.getTokenAccountBalance(deskAta).send().catch(() => ({ value: { amount: '0' } }))
      if (BigInt(value.amount) < USDC_INVENTORY / 2n) {
        ixs.push(getMintToCheckedInstruction({ mint: address(m), token: deskAta, mintAuthority: desk, amount: USDC_INVENTORY, decimals: 6 }))
      }
    }
  }
  await send(desk, ixs, 'desk token accounts + USDC inventory')

  const devVars = existsSync('.dev.vars') ? readFileSync('.dev.vars', 'utf8') : ''
  const set = (src: string, k: string, v: string) => (new RegExp(`^${k}=.*$`, 'm').test(src) ? src.replace(new RegExp(`^${k}=.*$`, 'm'), `${k}=${v}`) : `${src.trimEnd()}\n${k}=${v}\n`)
  let out = set(devVars, 'DESK_SECRET_KEY', JSON.stringify(deskBytes))
  if (!/^QUOTE_SECRET=.{32,}$/m.test(out)) out = set(out, 'QUOTE_SECRET', randomBytes(32).toString('hex'))
  writeFileSync('.dev.vars', out.trimStart(), { mode: 0o600 })

  const toml = readFileSync('wrangler.toml', 'utf8').replace(/^DEVNET_MINTS = .*$/m, `DEVNET_MINTS = '${JSON.stringify(mints)}'`)
  writeFileSync('wrangler.toml', toml)
  console.log('mints:', mints)
  console.log('wrote .dev.vars (secret) and wrangler.toml DEVNET_MINTS')
}

main().catch((e) => {
  console.error(e)
  process.exit(1)
})
