# Demo video: 3-minute script

Recorded on two Android emulators (left: host "Ana's phone", right: friend "Ben's phone"), each with the Fake Wallet. On-screen captions are in [brackets]. The voiceover runs about 380 words at a calm pace.

| Time | Screen | Voiceover |
|---|---|---|
| 0:00 to 0:15 | Host home screen: live price list in CZK with CoinGecko attribution | "Five friends, one restaurant bill in Prague: 1,200 crowns. One person paid by card. Now everyone owes them 300, but one friend holds SKR, another only BONK. Longtail Split fixes that in one tap." |
| 0:15 to 0:40 | Host: **Split a bill** → "Lokál dinner", 1200, CZK, 10 % tip, Ana/Ben/Cem → **Create bill** | "The host types the total in their own currency, adds a tip and splits it, equally or by what each person ordered. The money goes to their Seeker wallet." [Any of 23 currencies] |
| 0:40 to 0:55 | Host bill screen: QR code, "Ready to tap" badge, seats waiting | "Their phone now shows a QR code and, using NFC card emulation, becomes a tap-to-pay tag. Friends hold their phones back to back, or scan." [NFC Host Card Emulation · QR] |
| 0:55 to 1:10 | Friend: **Connect with Seeker** → Fake Wallet approve → **Get devnet demo tokens** | "Ben connects with Seeker Connect. On devnet he gets demo USDC, SKR, BONK and JUP, and he needs no SOL: our settlement desk pays the fees." |
| 1:10 to 1:45 | Friend: **Pay a friend** → bill opens → seat "Ben" → token **SKR** → quote card (amount, sparkline, liquidity, impact, attribution) | "The bill opens on Ben's phone. He picks his seat and pays with SKR. CoinGecko prices it live: 330 crowns is this many SKR. Before he pays, the app checks CoinGecko's on-chain pool data: about 900 thousand dollars of SKR liquidity, so the estimated price impact is tiny. On a thin long-tail token, he would get a warning, or be stopped." [CoinGecko: simple price · on-chain pools · 24h chart] |
| 1:45 to 1:55 | Switch token to BONK briefly, quote updates | "Any token works: here's the same seat in BONK." |
| 1:55 to 2:15 | Back to SKR → **Pay** → Fake Wallet **Authorize** → receipt "Paid" | "One approval in the wallet. In a single atomic transaction his SKR goes to the desk and exactly 14.63 USDC goes to the host, tagged with a Solana Pay reference for his seat." |
| 2:15 to 2:35 | Host screen: Ben's seat turns green, "14.63 USDC · paid in … SKR", progress 1/3 | "On the host's phone, Ben's seat turns green by itself. The app found the payment on-chain by its reference: USDC received and the token he used. No 'did you send it?'" |
| 2:35 to 2:50 | Friend pay screen of a Seeker host: **Seeker verified host** badge | "On Seeker, the app checks the Seeker Genesis Token on mainnet: if the host's address holds one, payers see 'Seeker verified host', a guard against scam QR codes." |
| 2:50 to 3:00 | Home with history; end card: "Longtail Split · CoinGecko API · Solana Mobile · devnet today, Jupiter mainnet path in the code" | "Longtail Split: split in your currency, pay with any token, settle in USDC. Built on CoinGecko data and Solana Mobile." |

## Recording checklist

- Both emulators run a release APK against the deployed Worker, with the CoinGecko key set (so the sparkline and logos load).
- Fresh Fake Wallet on each, so the authorize prompts appear.
- Host fiat set to CZK. Sample amounts: 1,200 Kč, 10 % tip, 4 seats including the host → 330 Kč each.
- Record with `adb shell screenrecord` on each emulator, then put them side by side (left host, right friend).
- The voiceover is added afterwards (by the user).
