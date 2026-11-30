# ZIMRA FDMS integration — test-only development

This branch is isolated from stable v1.5. Nothing here is certified or authorised for live fiscalisation. Do not install over a live till. Do not place credentials, private keys, activation keys, taxpayer records or certificates in this public repository.

## Design

Use the MIT-licensed [zimra-fdms SDK](https://github.com/munashe-chivandire/zimra-fdms) platform-independent core with a native Android Keystore ECDSA signer, HTTPS mutual-TLS transport and durable native state. The existing POS is a Java Activity + offline WebView, not React Native; adapt the core's interfaces rather than adding the React Native runtime. Pin and verify the upstream version before importing. Android OS support must be validated, including Keystore support.

Phase 1 adds a pure, unconnected receipt draft adapter and regression tests. The sales flow remains unchanged. Run `node tests/fiscal-draft.test.cjs`. All test taxes/HS codes are synthetic fixtures, not approved product classifications.

## Next stages

1. Create test device in the [ZIMRA test portal](https://fdmsops.zimra.co.zw/fdms-public/add-device). Register using test serial, device ID, activation key and device model. Store private device key only in Android Keystore; keep certificate metadata separately from APK signing credentials.
2. Implement native secure registration, certificate renewal, TLS trust and test-only endpoint allowlist. Retrieve taxpayer, branch, operating mode, applicable tax IDs and validity dates from GetConfig.
3. Manager-only per-SKU tax mapping. Prices tax-inclusive; use configured current FDMS tax IDs, distinguish exempt from zero-rated and obtain accountant-approved HS codes. Do not guess tax rates or classifications. The draft adapter checks mappings but does not yet check tax effective dates or product legal classification.
4. Implement a durable sale intent / fiscal journal with unique invoice references, recovery and reconciliation. Coordinate local stock and sales commits with numbered signed receipts, persist counters/hash chain and pending submits before network calls. No duplicate receipts after restart or ambiguous timeout. Do not silently revert to non-fiscal mode.
5. Fiscal day open, status, submit, close and offline handling according to device operating mode and applicable ZIMRA rules; do not close a day with unresolved receipts. Cash reconciliation is separate from FDMS day closure.
6. Print valid QR, taxpayer and device details, receipt numbers, taxes and verification data only from signed fiscal records. Credit notes link to original fiscal invoices; never erase fiscal transactions. Prevent duplicate credits. Backups must not rewind fiscal counters or transplant device keys.
7. Test simulator and real FDMS sandbox, including weighted meat, mixed taxes, cash change, duplicate prevention, lost responses, restart, credit notes, day close, physical QR/printing and certificate recovery. Build a separately installed test APK with test-only identity/signing. No production activation until ZIMRA onboarding and approval are complete.

References: [ZIMRA FDMS onboarding](https://www.zimra.co.zw/news/22-taxmans-corner/2307-compliance-with-the-zimra-fiscalisation-data-management-system-fdms), [HS codes](https://www.zimra.co.zw/news/2308-use-of-harmonized-system-codes-hs-codes-under-domestic-taxes-in-recording-of-sales-transactions-using-fiscal-devices).

## Phase 2 — isolated test enrollment build

The branch now installs as `zw.co.lawnlink.butcherypos.fiscaltest`, separate from the production package. Checkout and backup restore are blocked. Native Android test enrollment uses P-256 Keystore keys, PKCS#10 CSR, the fixed sandbox HTTPS endpoint, and read-only GetConfig/GetStatus with mutual TLS. A pending enrollment is recorded before RegisterDevice; ambiguous outcomes require ZIMRA recovery instead of a blind retry. Activation details are entered on the tablet, never committed. Do not uninstall the test APK or clear data after registration. Live connection must be verified on hardware; certificate renewal, receipt signing, QR, tax mapping, day lifecycle and journal remain incomplete.

## Phase 3 — SDK-backed sandbox laboratory

Pinned upstream commit `5eaf3e4fc680c7065c43927b6bf81e8c1ef7ee35` (0.4.1) bundled from source with its MIT license. Android native adapter supplies non-exportable ECDSA signing, fixed test-host mTLS transport, and atomic private preferences. Manager settings expose controlled open-day, $5 synthetic receipt (0.625kg at $8/kg, Non-VAT tax from FDMS, illustrative HS code), response/QR data, close-day and review. This is deliberately not connected to normal checkout. Ambiguous receipt/day writes stop further mutations; manual recovery is required for unresolved outcomes. QR bitmap/thermal printing, credit notes, tax mapping and fully automated crash recovery are not implemented. Test package and signing key unchanged.

## Phase 4 — sandbox POS checkout

Normal Sell submits online test fiscal invoices using explicit manager-configured per-SKU tax/HS mappings. A durable native intent precedes network submission; local sales and stock commit only after a complete response. Local recovery is idempotent when response and SDK state match; uncertain outcomes block further transactions for developer review. Fiscal refunds disabled until credit notes implemented. Receipt shows fiscal reference, tax and verification URL; physical QR bitmap printing remains pending. This build remains test-only; no production credentials or sales.

## Phase 5 — QR receipt rendering (v1.6.3)

ZXing core 3.5.3 generates the exact stored FDMS sandbox verification URL as a QR bitmap with a four-module quiet zone and medium error correction. Preview, Android PDF and Bluetooth ESC/POS raster output support it; plain receipt text retains the URL. PDF content is centered on the page. Reprints use stored fiscal references and never submit a new receipt. Hardware scan/print validation is still required. No fiscal credit notes or production activation in this build.

## Phase 6 — v1.6.4 full fiscal credit notes

Manager-only full cash credits use the original accepted fiscal invoice, original tax/price/quantity, required reason and negative amounts (ZIMRA RCPT022). The pinned SDK's sign multiplier is patched to avoid double-negating already-negative credit values. Durable POS intent blocks further submissions until resolved; validation errors block local refund/restock. Credit notes can be reprinted with QR. Partial credits, asymmetric half-cent weighted lines, automated uncertain-outcome recovery and live compliance approval remain pending. New weighted FDMS descriptions include (kg); receipt displays explicit price/kg. Old submitted invoices remain immutable.
