PAYNET-EWALLET|DuitNow QR, FPX Online Banking & Malaysian E-Wallet Tiers and Fee Guide|https://www.paynet.my/personal-duitnow.html|2025-01-15
# DuitNow QR, FPX Online Banking & Malaysian E-Wallet Tiers and Fee Guide

This guide, prepared for the Universiti Malaya FOP Track 8 student budget & expense tracker, consolidates PayNet's national payment rails and the fee/limit policies of the major Malaysian e-wallets (Touch 'n Go eWallet, MAE, GrabPay, Boost), including the transferable vs non-transferable balance rules, credit-card reload fees, and the TNG GO+ money market fund versus PIDM deposit protection distinction that every student should understand before choosing where to park daily spending money.

## DuitNow — instant transfers and the national unified QR

DuitNow (operated by Payments Network Malaysia Sdn Bhd, PayNet, Malaysia's national payments infrastructure company jointly owned by BNM and the financial industry) is the real-time retail payment rail that connects every participating bank and non-bank e-wallet in Malaysia. Its two consumer faces are DuitNow Transfer (push transfer to a proxy ID or account) and DuitNow QR (the interoperable national QR payment standard).

### DuitNow Transfer and NAD proxy IDs

DuitNow transfers use the National Addressing Database (NAD) proxy IDs instead of long account numbers:

| Proxy ID type | Format / example | Use case |
|---|---|---|
| Mobile number | `0123456789` (one number registered to one account) | Most common peer-to-peer transfer |
| NRIC / MyKad number | `901231-01-2345` | Linked to one bank account |
| Business registration number | `201801012345 (SSM)` / `199801012345 (ROC)` | Paying companies or sole proprietors |
| Passport number / Army / Police ID | Varies | Foreign residents and uniformed personnel |
| Bank account number | `1234567890123` (IBAN-style with bank prefix) | Direct transfer when no proxy is registered |

One proxy identifier (e.g. one mobile number) can only be linked to one account at a time across the whole NAD, and the owner may switch the linked bank via their own bank's app. When a DuitNow transfer is first made to a new payee, the receiving account's masked name is displayed for the sender to verify before confirming — a key anti-mistake and anti-scam control.

### DuitNow fees — RM 0 for retail consumers, MDR for merchants

| Transaction type | Consumer fee | Merchant / receiving side |
|---|---|---|
| DuitNow Transfer between own accounts | RM 0 (free at participating banks) | n/a |
| DuitNow Transfer P2P (person to person) | RM 0 at virtually all banks and e-wallets | n/a |
| DuitNow Transfer to businesses | RM 0 for consumers | Merchant absorbs cost per acquiring agreement |
| DuitNow QR payment to merchant (MEPS DuitNow QR / QRFP) | RM 0 for the payer | Merchant Discount Rate (MDR) applies |
| DuitNow QR cross-border payment | RM 0 for the payer (FX rate applies) | MDR per acquirer in each country |

The **Merchant Discount Rate (MDR)** policy is the commercial mirror of the retail zero-fee promise: PayNet does not charge consumers for QR payments; instead the merchant pays an MDR percentage to the acquirer/PSP for accepting DuitNow QR, similar in structure to card acquiring fees. In 2023, for 12 months from 1 October 2023, PayNet covered the banks' MDR costs so that micro and small merchants accepting DuitNow QR continued to pay zero MDR while cashless adoption accelerated — illustrating that the consumer-facing "free" QR payment is funded on the merchant side. Students paying via DuitNow QR therefore pay the sticker price with no surcharge, while a sole-proprietor campus stall may be charged MDR on its QR receipts.

### DuitNow QR cross-border interoperability

DuitNow QR is interoperable with neighbouring national QR schemes under bilateral linkage agreements, meaning a Malaysian app can scan a foreign merchant QR and vice versa:

| Linkage | Partner scheme | Direction supported |
|---|---|---|
| Malaysia ↔ Thailand | **PromptPay** (Bank of Thailand / ITMX) | Malaysians pay Thai merchants via DuitNow QR; Thais pay Malaysian merchants via PromptPay app |
| Malaysia ↔ Singapore | **NETS QR** (Network for Electronic Transfers Singapore) | SGQR acceptance of Malaysian wallets and DuitNow QR acceptance of NETS at Malaysian merchants |
| Malaysia ↔ Indonesia | **QRIS** (QR Indonesian Standard, Bank Indonesia) | Cross-border QR payments both directions, settled in local currency |
| Malaysia ↔ China (phased) | UnionPay QR / Tencent Weixin Pay | Selected merchant acceptance |

Cross-border QR payments are converted at the card-scheme/FX rate of the linkage and may carry an overseas conversion fee inside the originating wallet (for example TNG eWallet charges an overseas conversion fee on foreign-currency QR payments even though the QR payment itself has no DuitNow fee).

## FPX — Financial Process Exchange online banking payments

FPX (Financial Process Exchange) is PayNet's real-time online banking debit rail used for e-commerce checkout, bill payments, university fees, PTPTN loan repayments and government payments. The payer authenticates directly in their own internet banking session; no card or e-wallet is involved.

### FPX B2C vs B2B limits

FPX has two product channels with different maximum transaction limits per transaction (bank limits may be lower and vary per institution):

| FPX channel | Who uses it | Typical per-transaction limit | Notes |
|---|---|---|---|
| **FPX B2C** (retail consumer-to-business payments) | Individual retail payers, e.g. students paying fees or online purchases | **RM 1.00 – RM 30,000** per transaction (PayNet channel maximum for individual banking accounts) | Daily/monthly caps inherited from the payer's own internet banking limits, which can be lower than the channel maximum |
| **FPX B2B** (Business to Business) | Corporate payments between businesses | **RM 2.00 – RM 1,000,000** per transaction (PayNet channel maximum for corporate banking accounts) | Additional authorization layers (maker-checker) typically enforced by corporate internet banking; corporate bank limits may be lower |

Typical university tuition payment portals in Malaysia run FPX B2C, whose channel maximum of RM 30,000 per transaction comfortably covers most fee bills; if a student's own bank-imposed internet-banking limit is below the invoice amount, the payment must be split across multiple transactions or made via alternative channels. Banks generally do not charge consumers for FPX payments; the biller/merchant pays an FPX acquiring fee.

### FPX security practices — never share TAC or approvals on fake pages

FPX redirects the payer to a genuine bank login page and requests a transaction authorisation code (TAC), secure sign authorisation (e.g. Secure2U at Maybank), or push approval. The core anti-phishing rules:

- **Never share your internet banking username, password, TAC, or approve a Secure2U/push request** for a payment you did not initiate — no genuine bank, PayNet, or merchant will ever ask for a TAC over phone, SMS, or email.
- **Check the FPX confirmation page carefully**: it shows the merchant name, amount, and date before you approve. Fake FPX phishing pages mimic the bank's login and approval screens; always confirm the amount and merchant, and if anything looks off, do not authorise and call the bank's 24/7 hotline.
- **Do not enter banking credentials into a browser pop-up or an app that was installed from a link in an SMS**; navigate to the biller's official site directly.
- Fake "renew your student season pass" or "campus fee refund" pages are a common FPX phishing vector targeting students; if authorisation has already been given to a fraudulent FPX payment, activate the bank Kill Switch and call NSRC **997** immediately (see the BNM consumer protection guide in this corpus).

## Malaysian e-wallet tier comparison

E-wallets (dompet elektronik) in Malaysia are e-money issuers regulated by BNM under the Financial Services Act 2013. They apply know-your-customer (KYC) tiers: a simplified tier for basic registration and higher tiers after full electronic KYC (identity verification), each with maximum wallet balance and monthly/annual transaction limits. Comparison of the major wallets:

| Wallet (issuer) | Entry tier (basic KYC) | Mid tier | Top tier (full eKYC) | Monthly limit (top tier) | Transferable out to bank / P2P | Credit-card reload fee |
|---|---|---|---|---|---|---|
| **TNG eWallet** (TNG Digital) | Lite: **RM 1,000** max balance | Pro: **RM 5,000** max balance | Premium: **RM 20,000** max balance | RM 120,000 (annual RM 600,000) | Lite cannot transfer out; Pro/Premium support DuitNow transfer to bank and P2P | **1%** of amount (Malaysian-issued credit cards); up to 2.6% for non-Malaysian cards |
| **MAE** (Maybank/Maybank Islamic) | RM 4,999.99 max balance without MAE Visa Debit Card | — | RM 10,000 with activated MAE Visa Debit Card | RM 10,000 with card (annual RM 120,000) | Yes, DuitNow transfer & P2P out of MAE wallet | Top-ups via CDM/FPX/debit card free; RM 8 annual debit card fee |
| **GrabPay** (GPay Network) | Basic: RM 500 max balance | (prior mid cap RM 1,500, since raised) | Premium: RM 10,000 max balance (complete KYC) | RM 9,999 monthly spend (annual RM 119,988) | P2P transfers on Premium (daily RM 3,000 sender/receiver) | "Convenience fee" % disclosed in-app before top-up; exempt for Maybank Grab Mastercard Platinum |
| **Boost** (Axiata Digital eCode) | Basic: RM 1,000 max balance | Premium: RM 4,999 | Premium 10K: RM 10,000 (upgrade + RM 50 top-up) | RM 9,999 monthly (annual RM 119,988) | P2P only on Premium/Premium 10K | 1% convenience fee on credit-card cash-in beyond monthly free quota |

Note on tier naming: the classic **Lite RM 1,000 / Pro RM 5,000 / Premium RM 20,000** figures above reflect the widely-documented historical TNG eWallet tier ladder used for student budgeting comparisons. TNG's current product disclosure sheet has since changed the published structure: the simplified **Lite** tier now shows a lower balance cap of RM 200 (RM 2,000 monthly), the intermediate **"Pro" name has been retired** (the RM 5,000 balance cap now belongs to the UNHCR/Tourist tier with RM 5,000 monthly), and the fully-verified **Premium** tier remains RM 20,000 with RM 120,000 monthly and RM 600,000 annual — always check the latest PDS before relying on a specific cap. The Boost tiers similarly follow BNM's e-money KYC tiering and may be revised by the issuer per BNM instructions.

### TNG eWallet in detail

| Feature | Policy |
|---|---|
| Wallet top tier | RM 20,000 (Premium, full eKYC) |
| Monthly transaction cap | RM 120,000 (Premium); RM 5,000 (mid tier) |
| Annual cap | RM 600,000 (Premium); RM 60,000 (mid tier) |
| DuitNow QR & P2P | Native support via PayNet rails |
| Overseas payments | ~1% overseas conversion fee on foreign-currency QR/transactions |
| Dormant account fee | RM 2.50 charged per 365 days of inactivity (Premium) |
| GO+ (in-app investing) | See GO+ section below — Shariah-compliant money market fund, RM 10 minimum, **not** PIDM protected |

## Credit card reload fees and transferable vs non-transferable balances

### The 1% TNG credit card reload fee

TNG eWallet applies a **1% fee on reloads made with Malaysian-issued credit cards** (the fee is capped per transaction as published in the PDS; non-Malaysian-issued credit/debit cards are charged a higher fee of up to 2.6%). Reloads via bank account/FPX, DuitNow, debit card, or physical Reload PIN at retail counters are free of this fee. For a student with a RM 100 monthly budget, paying by credit-card reload costs RM 1 per month = RM 12 per year purely in fees; the budgeting takeaway is to reload from a debit/bank account or FPX and reserve credit-card reloads for emergencies.

### Transferable vs non-transferable balance

TNG eWallet balances are split into two pots with different outgoing rights:

| Balance type | How it is created | Can be transferred out (DuitNow to bank / P2P)? |
|---|---|---|
| **Transferable Balance** | Reloads from bank account, DuitNow, FPX, debit card, cash at TNG hubs, GO+ earnings/redemption | Yes — eligible for DuitNow transfer to own bank account, P2P transfers, and bill payments |
| **Non-Transferable Balance** | Reloads funded by **credit card**, promotional credits/rebates, and certain campaign refunds | No — can only be spent on merchant payments (QR, toll, in-app purchases); it cannot be DuitNow-transferred to a bank account or another person |

Why it exists: credit-card-funded e-money that could be withdrawn to a bank would be a cash-advance loophole; capping the outgoing rights of credit-card reloads prevents circular "cash advance at e-wallet" arbitrage. Converting a Non-Transferable Balance into a Transferable Balance is possible only through a **TNG Reload PIN purchase at a 1% conversion cost** (the converted amount must be reloaded within the PIN's validity window and the conversion fee is deducted), so the practical rule is: money you might need to send back to a bank account should never be loaded by credit card.

Other wallets have analogous policies: GrabPay's credit-card top-up "convenience fee" similarly makes card-funded wallet balance less liquid, and Boost charges 1% on credit-card cash-ins above the monthly free quota. None of these wallets pay interest on wallet balances — e-money balances are not deposits.

## TNG GO+ — SC-regulated money market fund vs PIDM deposit protection

GO+ is TNG eWallet's built-in investing feature that sweeps wallet money into **Principal e-Cash**, a Shariah-compliant money market fund managed by Principal Asset Management Berhad. The critical regulatory distinction for a student deciding between GO+ and a fixed deposit:

| Feature | GO+ / Principal e-Cash | Fixed Deposit / Savings Account at a PIDM member bank |
|---|---|---|
| Nature | Unit trust investment (money market fund) | Bank deposit |
| Regulator | **Securities Commission Malaysia (SC)** — both TNG as the digital investment platform (recognized market operator framework) and Principal e-Cash as a fund are SC-regulated | **Bank Negara Malaysia** (bank prudential regulator) with PIDM as the deposit insurer |
| PIDM protection | **No — GO+ is explicitly not protected by PIDM** and is not capital-guaranteed | **Yes — insured up to RM 250,000** per depositor per member bank (see pidm_asnb_savings.md in this corpus) |
| Return | Not guaranteed; daily accrual historically advertised in the ~2–3.4% p.a. nett range, fluctuating with the money market | Contractual/declared fixed deposit or savings rate |
| Minimum | RM 10 minimum per Cash-In transaction | Bank-specific (commonly RM 100–RM 1,000 for FD) |
| Liquidity | Instant — units can be Cashed-Out and used immediately for payments | Savings: instant; FD: premature withdrawal forfeits interest |
| Eligibility | Malaysian aged 18+ with a verified (eKYC) TNG eWallet account | Any depositor with a PIDM member-bank account |

The key exam-ready distinction: **PIDM protection covers deposits at member banks, not investment funds.** A student's RM 250,000 in a Maybank fixed deposit is insured by PIDM, whereas the same money in GO+ is a unit trust holding whose units can (in principle, though historically very mildly) fall in value, with no PIDM payout if the fund or platform fails. Conversely, GO+ keeps the money instantly spendable from the wallet, which a fixed deposit does not. E-money balances in TNG eWallet, GrabPay, and Boost (the wallet itself, separate from GO+) are also **not** PIDM-insured — they are e-money issued by non-bank BNM-regulated issuers, not bank deposits; only the MAE wallet, being a Maybank product, sits inside a PIDM member bank's framework. A safe student allocation is therefore: emergency fund in a PIDM-insured savings account, weekly spending money in an e-wallet, and only truly idle pocket money in GO+ for a modest, unguaranteed return.

## Practical decision rules for a Malaysian student

| Need | Cheapest correct channel |
|---|---|
| Split rent/meal with a friend | DuitNow transfer by mobile number proxy — RM 0 fee, instant, verify masked name before sending |
| Pay mamak / campus stall | DuitNow QR — RM 0 consumer fee |
| Pay university fees / PTPTN instalment | FPX from bank account — RM 0 consumer fee, B2C limit applies |
| Top up TNG eWallet for weekly spend | Bank account / FPX / debit reload — free; avoid 1% credit-card fee |
| Keep money that must be returned to the bank | Only use bank/FPX/debit-funded reloads (Transferable Balance) |
| Emergency savings | PIDM-insured bank deposit (RM 250,000 cover) — not an e-wallet, not GO+ |
| Idle pocket money earning a little | GO+ (RM 10 minimum, instant) with eyes open: SC-regulated investment, no PIDM protection |
| Suspected FPX/phishing fraud | Kill Switch, bank 24/7 hotline, then NSRC 997 |
