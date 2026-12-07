// Checks the mainnet settlement path without spending anything: builds the exact
// transaction /v1/pay-tx would return in mainnet mode (Jupiter ExactOut into the host's USDC
// account + Solana Pay reference + memo) for a funded public wallet, and asks a mainnet RPC to
// simulate it (sigVerify off). Nothing is signed or sent.
//   node --experimental-strip-types scripts/simulate-mainnet.ts [SOL|JUP|BONK|SKR]

import { address, createSolanaRpc, generateKeyPairSigner } from '@solana/kit'
import { buildJupiterTransaction } from '../src/jupiter.ts'
import { tokenBySymbol, USDC_MAINNET, WSOL_MINT } from '../src/tokens.ts'

const rpc = createSolanaRpc(process.env.MAINNET_RPC_URL ?? 'https://api.mainnet-beta.solana.com')
const symbol = (process.argv[2] ?? 'SOL').toUpperCase()
// A large public exchange wallet that holds SOL and many SPL tokens (read-only use for simulation).
const PAYER = process.env.SIM_PAYER ?? '9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM'

async function main() {
  const t = tokenBySymbol(symbol)
  if (!t) throw new Error('unknown token')
  const host = (await generateKeyPairSigner()).address // fresh host: its USDC account gets created
  const reference = (await generateKeyPairSigner()).address
  const usdcRaw = 13_303_770n
  const { transaction, inAmount, maxInAmount } = await buildJupiterTransaction(rpc, {
    payer: address(PAYER),
    host,
    reference,
    usdcMint: address(USDC_MAINNET),
    usdcRaw,
    inputMint: address(t.native ? WSOL_MINT : t.mainnetMint),
    slippageBps: 100,
    billId: 'simMainnet01',
    seat: 1,
  })
  console.log(`${symbol}: Jupiter wants ${inAmount} raw in (max ${maxInAmount}) for ${usdcRaw} raw USDC`)
  const sim = await rpc
    .simulateTransaction(transaction as never, { encoding: 'base64', sigVerify: false, replaceRecentBlockhash: true, commitment: 'confirmed', innerInstructions: false })
    .send()
  const v = sim.value
  if (v.err) {
    console.log('SIMULATION ERROR', JSON.stringify(v.err, (_, x) => (typeof x === 'bigint' ? x.toString() : x)))
    console.log((v.logs ?? []).slice(-15).join('\n'))
    process.exit(1)
  }
  console.log(`simulation OK, ${v.unitsConsumed} CU; last logs:\n` + (v.logs ?? []).slice(-4).join('\n'))
}

main().catch((e) => {
  console.error(e)
  process.exit(1)
})
