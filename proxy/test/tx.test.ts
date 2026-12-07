import { describe, expect, it } from 'vitest'
import { AccountRole, address, generateKeyPairSigner } from '@solana/kit'
import { SYSTEM_PROGRAM_ADDRESS } from '@solana-program/system'
import { TOKEN_PROGRAM_ADDRESS } from '@solana-program/token'
import { MEMO_PROGRAM_ADDRESS } from '@solana-program/memo'
import { ata, buildDeskInstructions, memoText } from '../src/desk.ts'
import { signToken, verifyToken } from '../src/sign.ts'

const SECRET = 'test-secret-that-is-long-enough-123'

describe('quote tokens', () => {
  it('round-trips and rejects tampering and expiry', async () => {
    const tok = await signToken(SECRET, { payRaw: '100', exp: Date.now() + 1000 })
    expect((await verifyToken<{ payRaw: string; exp: number }>(SECRET, tok))?.payRaw).toBe('100')

    const [body, sig] = tok.split('.')
    const forged = JSON.parse(atob(body.replace(/-/g, '+').replace(/_/g, '/')))
    forged.payRaw = '1'
    const forgedBody = btoa(JSON.stringify(forged)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
    expect(await verifyToken(SECRET, `${forgedBody}.${sig}`)).toBeNull()
    expect(await verifyToken('another-secret-that-is-long-enough', tok)).toBeNull()
    expect(await verifyToken(SECRET, tok, Date.now() + 5000)).toBeNull()
    expect(await verifyToken(SECRET, 'garbage')).toBeNull()
  })
})

describe('desk transaction layout', async () => {
  const desk = await generateKeyPairSigner()
  const payer = (await generateKeyPairSigner()).address
  const host = (await generateKeyPairSigner()).address
  const reference = (await generateKeyPairSigner()).address
  const usdcMint = (await generateKeyPairSigner()).address
  const skrMint = (await generateKeyPairSigner()).address
  const common = { payer, host, reference, usdcMint, usdcRaw: 13_333_334n, billId: 'b1llIdAbc', seat: 2 }

  it('SPL payment: create host ATA, payer->desk, desk->host with reference, memo', async () => {
    const ixs = await buildDeskInstructions(desk, { ...common, payMint: skrMint, payRaw: 1_600_000_000n, payDecimals: 6 })
    expect(ixs.map((i) => i.programAddress)).toEqual([
      'ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL',
      TOKEN_PROGRAM_ADDRESS,
      TOKEN_PROGRAM_ADDRESS,
      MEMO_PROGRAM_ADDRESS,
    ])
    const [create, payIn, payOut, memo] = ixs
    expect(create.accounts?.[0].address).toBe(desk.address) // desk pays rent
    expect(create.accounts?.[1].address).toBe(await ata(host, usdcMint))

    // payer -> desk, signed by the payer
    expect(payIn.accounts?.[0].address).toBe(await ata(payer, skrMint))
    expect(payIn.accounts?.[2].address).toBe(await ata(desk.address, skrMint))
    expect(payIn.accounts?.[3]).toMatchObject({ address: payer, role: AccountRole.READONLY_SIGNER })

    // desk -> host, exact USDC, with the Solana Pay reference as an extra read-only key
    expect(payOut.accounts?.[0].address).toBe(await ata(desk.address, usdcMint))
    expect(payOut.accounts?.[2].address).toBe(await ata(host, usdcMint))
    expect(payOut.accounts?.at(-1)).toEqual({ address: reference, role: AccountRole.READONLY })
    // transferChecked data: [12, amount u64 LE, decimals]
    const data = payOut.data!
    expect(data[0]).toBe(12)
    expect(new DataView(data.buffer, data.byteOffset + 1, 8).getBigUint64(0, true)).toBe(13_333_334n)

    expect(new TextDecoder().decode(memo.data)).toBe(memoText('b1llIdAbc', 2))
  })

  it('USDC payment goes payer -> host directly', async () => {
    const ixs = await buildDeskInstructions(desk, { ...common, payMint: usdcMint, payRaw: 13_333_334n, payDecimals: 6 })
    expect(ixs).toHaveLength(3)
    expect(ixs[1].accounts?.[0].address).toBe(await ata(payer, usdcMint))
    expect(ixs[1].accounts?.[2].address).toBe(await ata(host, usdcMint))
    expect(ixs[1].accounts?.at(-1)?.address).toBe(reference)
  })

  it('SOL payment uses a system transfer to the desk', async () => {
    const ixs = await buildDeskInstructions(desk, { ...common, payMint: null, payRaw: 200_000_000n, payDecimals: 9 })
    expect(ixs[1].programAddress).toBe(SYSTEM_PROGRAM_ADDRESS)
    expect(ixs[1].accounts?.[0]).toMatchObject({ address: payer, role: AccountRole.WRITABLE_SIGNER })
    expect(ixs[1].accounts?.[1].address).toBe(desk.address)
  })

  it('rejects nothing silently: addresses are validated', () => {
    expect(() => address('not-an-address')).toThrow()
  })
})
