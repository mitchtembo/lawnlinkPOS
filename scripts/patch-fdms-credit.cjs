// Pinned SDK 0.4.1 multiplies credit counters by -1 even when wire amounts
// are already negative. ZIMRA RCPT022 requires negative sale-line prices
// for CreditNote. Normalize the sign once, preserving legacy positive vectors.
const fs=require('node:fs');
const path=process.argv[2];
let s=fs.readFileSync(path,'utf8');
const old='const sign = receipt.receiptType === "CreditNote" ? -1 : 1;';
if(s.split(old).length!==2)throw Error('Pinned SDK counter implementation changed; review before build');
s=s.replace(old,'const sign = receipt.receiptType === "CreditNote" && receipt.receiptTotal > 0 ? -1 : 1;');
fs.writeFileSync(path,s);
