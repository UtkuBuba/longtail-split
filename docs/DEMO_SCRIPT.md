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

## Voiceover for the recorded take (`docs/demo-raw-side-by-side.mp4`, 2:55)

Left is the host, right is the friend. These are the real timestamps of the recording; read at a relaxed pace.

| Time | On screen | Say |
|---|---|---|
| 0:00 to 0:20 | Host connects with Seeker Connect and switches the price list to CZK | "Five friends, one restaurant bill in Prague. The host opens Longtail Split and connects their Seeker wallet. Prices come live from CoinGecko, in Czech crowns or any of 23 currencies." |
| 0:20 to 0:58 | Host fills in the bill: "Lokal dinner", 1,200 Kč, 10 % tip, four people | "1,200 crowns plus a 10 % tip, split four ways. The host already paid by card, so three friends owe 330 crowns each." |
| 0:58 to 1:10 | Host's QR / tap screen; friend connects their wallet | "The host's phone now shows a QR code and acts as an NFC tag, so friends can just tap phones. Ben connects his wallet." |
| 1:10 to 1:35 | Friend: demo tokens, opens the bill, picks the seat "Ben" | "On devnet Ben gets demo tokens. No SOL needed: our settlement desk pays the fees. He scans the host's code, the bill opens, and he picks his seat." *(Emulators have no camera or NFC, so the link is opened directly here.)* |
| 1:35 to 2:00 | SKR quote: amount, 24h sparkline, liquidity $878k, impact 0.003 %, CoinGecko attribution | "He pays with SKR. CoinGecko prices it live: 330 crowns is 1,792 SKR. Before he pays, the app reads CoinGecko's on-chain pool data: almost 900 thousand dollars of liquidity, so the price impact is tiny. A thin long-tail token would get a warning, or be blocked." |
| 2:00 to 2:20 | Switches to BONK and back to SKR | "Any token works: the same seat is 7.5 million BONK." |
| 2:20 to 2:45 | Fake Wallet "Sign transaction" → Authorize | "One approval in the wallet. In one atomic transaction his SKR goes to the desk and exactly 14.65 USDC goes to the host, tagged with a Solana Pay reference for his seat." |
| 2:45 to 2:55 | Friend: "Paid" receipt. Host: Ben's seat turns green, "14.65 USDC · paid in 1,792.61 SKR", 1/3 paid | "And on the host's phone, Ben's seat turns green by itself: found on-chain, USDC received. Longtail Split: split in your currency, pay with any token, settle in USDC." |

Keep under 3:00 in total. If there is room, a 5-second card at the end can mention the Seeker Genesis Token badge ("Seeker verified host") and the Jupiter mainnet path.
