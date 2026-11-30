/* Sandbox diagnostics; never used by production checkout. */
(function(){
'use strict';
let busy=false;
const E=()=>window.FDMS;
const native=(method,...args)=>{const r=JSON.parse(NativePOS[method](...args));if(r.error)throw Error(r.error);return r.value};
const storage={get:async k=>native('fiscalStorage','get',k,''),set:async(k,v)=>{native('fiscalStorage','set',k,v)},delete:async k=>{native('fiscalStorage','delete',k,'')}};
const read=async k=>{const v=await storage.get(k);return v?JSON.parse(v):null};
const write=async(k,v)=>storage.set(k,JSON.stringify(v));
const text=v=>JSON.stringify(v,null,2);
function makeDevice(){
  const sdk=E();if(!sdk)throw Error('Upstream fiscal engine not bundled');
  const identity=native('fiscalIdentity');
  const device=new sdk.FiscalDevice(identity,{
    signer:{sign:async bytes=>sdk.fromBase64(native('fiscalSign',sdk.toBase64(bytes))),publicKeySpki:async()=>{throw Error('Registration is handled by Android')}},
    transport:{request:async req=>{try{return native('fiscalRequest',JSON.stringify(req))}catch(e){throw new sdk.TransportError(e.message)}}},
    storage
  },{environment:'test',retries:0});
  return {device,identity,sdk};
}
function output(value){const el=document.getElementById('fiscal-out');if(el)el.textContent=typeof value==='string'?value:text(value)}
async function context(){
  const c=makeDevice();await c.device.loadPersistedState();c.config=await c.device.getConfig();c.status=await c.device.getStatus();return c;
}
async function guard(c){
  if(await storage.get('pos-intent')||await storage.get('lab-intent')||await c.device.pendingReceipt())throw Error('A test receipt is unresolved. Use Review pending; do not submit another receipt.');
  const action=await read('lab-day-action');
  if(action){
    if(action.type==='close'&&c.status.fiscalDayStatus==='FiscalDayClosed'){await c.device.clearPersistedState();await storage.delete('lab-day-action');}
    else throw Error('A fiscal day operation is unresolved. Check status; do not repeat it blindly.');
  }
}
async function status(){
 const c=await context();return {device:c.identity.deviceId,mode:c.config.deviceOperatingMode,day:c.status.fiscalDayStatus,lastFiscalDay:c.status.lastFiscalDayNo,lastGlobal:c.status.lastReceiptGlobalNo,localDay:c.device.getState(),pending:await read('lab-intent'),dayAction:await read('lab-day-action'),taxes:c.config.applicableTaxes};
}
async function open(){
 const c=await context();await guard(c);
 if(c.config.deviceOperatingMode!=='Online'||c.status.fiscalDayStatus!=='FiscalDayClosed')throw Error('Expected an online device with a closed fiscal day');
 await write('lab-day-action',{type:'open',time:new Date().toISOString()});
 const res=await c.device.openDay();
 await storage.delete('lab-day-action');return {message:'Fiscal day opened (TEST)',response:res,state:c.device.getState()};
}
async function submit(){
 const c=await context();await guard(c);
 const state=c.device.getState();
 if(c.config.deviceOperatingMode!=='Online'||c.status.fiscalDayStatus!=='FiscalDayOpened'||!state||state.fiscalDayNo!==c.status.lastFiscalDayNo)throw Error('Open the fiscal day on this tablet first; no matching local day state');
 if(state.redErrors?.length)throw Error('Red validation errors require review');
 if((c.status.lastReceiptGlobalNo??0)!==state.receiptGlobalNo)throw Error('Server and local receipt counters differ');
 const tax=c.config.applicableTaxes.find(t=>/non.?vat/i.test(t.taxName)&&t.taxPercent===0&&(!t.validFrom||Date.parse(t.validFrom)<=Date.now())&&(!t.validTill||Date.parse(t.validTill)>=Date.now()));
 if(!tax)throw Error('No active Non-VAT 0% tax configured for the test device');
 const invoice='TEST-'+c.identity.deviceId+'-'+(state.receiptGlobalNo+1);
 const sale={items:[{sku:'TEST-BEEF',name:'TEST Beef Steak',unit:'kg',price:800,qty:625}],total:500,cash:1000,change:500};
 const draft=LawnlinkFiscalDraft.buildSaleDraft(sale,{'TEST-BEEF':{taxId:tax.taxID,hsCode:'02013000'}},c.config.applicableTaxes,invoice);
 const prepared=await c.device.signReceipt(c.sdk.receiptInputFromJson(draft));
 await write('lab-intent',prepared);await storage.delete('lab-response');
 const result=await c.device.submitPrepared(prepared);
 const record={receipt:result.receipt,response:result.response,qrData:result.qrData,verified:false};
 await write('lab-record',record);await storage.delete('lab-intent');return record;
}
async function review(){
 const c=await context(),intent=await read('lab-intent'),response=await read('lab-response');
 if(!intent)return {message:'No diagnostic receipt intent',pending:await c.device.pendingReceipt(),last:await read('lab-record')};
 // Only automatically finalize if SDK has already durably advanced state and
 // a matching complete server response is available. Never guess validation colour.
 const state=c.device.getState(),pending=await c.device.pendingReceipt();
 if(!pending&&state?.receiptGlobalNo===intent.receipt.receiptGlobalNo&&response?.receipt?.invoiceNo===intent.receipt.invoiceNo){
  const record={receipt:response.receipt,response:response.response,qrData:c.device.qrData(intent),verified:false};await write('lab-record',record);await storage.delete('lab-intent');return record;
 }
 return {message:'Unresolved outcome: do not retry or close. Send this status to developer for recovery.',intent,server:c.status,pending:!!pending,matchingResponse:response?.receipt?.invoiceNo===intent.receipt.invoiceNo};
}
async function close(){
 const c=await context();await guard(c);
 const state=c.device.getState();
 if(c.status.fiscalDayStatus!=='FiscalDayOpened'||!state||state.fiscalDayNo!==c.status.lastFiscalDayNo)throw Error('No matching open fiscal day');
 if((c.status.lastReceiptGlobalNo??0)!==state.receiptGlobalNo||state.redErrors?.length)throw Error('Receipt counters or validation errors require review');
 await write('lab-day-action',{type:'close',time:new Date().toISOString()});
 const res=await c.device.closeDay();
 return {message:'Close request accepted; use Refresh status to check final closure',response:res};
}
async function refresh(){const c=await context();const action=await read('lab-day-action');if(action?.type==='close'&&c.status.fiscalDayStatus==='FiscalDayClosed'){await c.device.clearPersistedState();await storage.delete('lab-day-action')}else if(action?.type==='open'&&c.status.fiscalDayStatus==='FiscalDayOpened'&&c.device.getState()?.fiscalDayNo===c.status.lastFiscalDayNo){await storage.delete('lab-day-action')}return status()}
const commands={refresh,open,submit,review:async()=>await storage.get('pos-intent')?recoverPos(commitFiscalLocal):review(),close,last:async()=>await read('lab-record')||'No completed test receipt'};
function run(cmd){
 if(busy)return;
 if(['open','submit','close'].includes(cmd)&&!confirm('Perform '+cmd+' against ZIMRA TEST only?'))return;
 busy=true;document.querySelectorAll('[data-fiscal-command]').forEach(b=>b.disabled=true);output('Connecting to FDMS test environment...');
 setTimeout(async()=>{try{output(await commands[cmd]())}catch(e){output('Stopped: '+e.message+'\nUse Refresh status / Review pending before retrying any write.')}finally{busy=false;document.querySelectorAll('[data-fiscal-command]').forEach(b=>b.disabled=false)}},75);
}
function show(){
 if(busy)return;
 modal('<div class="heading"><h2>FDMS TEST lab</h2><button id="fiscal-dismiss">×</button></div><p class="hint">Sandbox only. Open day, submit a fixed $5 diagnostic meat sale, review the response and close. No stock or till records are changed. Do not repeat uncertain requests.</p><div class="fiscal-controls"><button data-fiscal-command="refresh">Refresh status</button><button data-fiscal-command="open">Open fiscal day</button><button class="primary" data-fiscal-command="submit">Submit $5 test receipt</button><button data-fiscal-command="last">Last receipt / QR data</button><button data-fiscal-command="review">Review pending</button><button data-fiscal-command="close">Close fiscal day</button></div><pre id="fiscal-out" style="white-space:pre-wrap;overflow-wrap:anywhere;max-height:40vh;overflow:auto">Select Refresh status first.</pre>');
 document.querySelectorAll('[data-fiscal-command]').forEach(b=>b.onclick=()=>run(b.dataset.fiscalCommand));document.getElementById('fiscal-dismiss').onclick=()=>{if(!busy)closeModal()};
}

async function fiscalCheckout(sale,mappings,commitLocal,credit=null){
 if(busy)throw Error('Fiscal engine busy');
 busy=true;
 try{
  const c=await context();await guard(c);
  const state=c.device.getState();
  if(c.config.deviceOperatingMode!=='Online'||c.status.fiscalDayStatus!=='FiscalDayOpened'||!state||state.fiscalDayNo!==c.status.lastFiscalDayNo)throw Error('Ask manager to open fiscal day first');
  if(state.redErrors?.length||(c.status.lastReceiptGlobalNo??0)!==state.receiptGlobalNo)throw Error('Fiscal counters or validation errors need review');
  const taxes=c.config.applicableTaxes.filter(t=>(!t.validFrom||Date.parse(t.validFrom)<=Date.now())&&(!t.validTill||Date.parse(t.validTill)>=Date.now()));
  const invoice=(credit?'TEST-CN-':'TEST-POS-')+c.identity.deviceId+'-'+(state.receiptGlobalNo+1);
  if(credit&&sale.fiscal.deviceId!==c.identity.deviceId)throw Error('Original belongs to a different device');
  const draft=credit?LawnlinkFiscalDraft.buildCreditDraft(sale,credit.reason,invoice):LawnlinkFiscalDraft.buildSaleDraft(sale,mappings,taxes,invoice);
  const prepared=await c.device.signReceipt(c.sdk.receiptInputFromJson(draft));
  const intent={sale,credit,prepared,deviceId:c.identity.deviceId,fiscalDayNo:state.fiscalDayNo};
  await write('pos-intent',intent);await storage.delete('lab-response');
  const result=await c.device.submitPrepared(prepared);
  const record=makeRecord(intent,result.receipt,result.response,result.qrData);
  await write('pos-record',record);
  if(record.credit&&(record.response.validationErrors||[]).length)throw Error('Credit note has FDMS validation errors; do not refund. Manager review required');
  commitLocal(record);
  await storage.delete('pos-intent');
  return record;
 }finally{busy=false}
}
function makeRecord(intent,receipt,response,qrData){
 if(!response||!Number.isSafeInteger(response.receiptID)||response.receiptID<=0||!response.receiptServerSignature?.signature||receipt.invoiceNo!==intent.prepared.receipt.invoiceNo||!Array.isArray(response.validationErrors??[]))throw Error('Incomplete FDMS response; review pending');
 return {sale:intent.sale,credit:intent.credit||null,deviceId:intent.deviceId,fiscalDayNo:intent.fiscalDayNo,receipt,response,qrData:qrData||null,verified:false};
}
async function recoverPos(commitLocal){
 if(busy)throw Error('Fiscal engine busy');busy=true;
 try{
  const intent=await read('pos-intent');if(!intent)return 'No pending POS sale';
  const c=await context(),state=c.device.getState(),pending=await c.device.pendingReceipt(),response=await read('lab-response');
  if(!pending&&state?.receiptGlobalNo===intent.prepared.receipt.receiptGlobalNo&&response?.receipt?.invoiceNo===intent.prepared.receipt.invoiceNo){
   const record=makeRecord(intent,response.receipt,response.response,c.device.qrData(intent.prepared));
   await write('pos-record',record);if(record.credit&&(record.response.validationErrors||[]).length)throw Error('Credit note has FDMS validation errors; do not refund');commitLocal(record);await storage.delete('pos-intent');return 'POS sale recovered. Reprint from Sales.';
  }
  return 'Unresolved POS sale. Do not retry or close. Developer review required. Invoice '+intent.prepared.receipt.invoiceNo+'; server last global '+c.status.lastReceiptGlobalNo;
 }finally{busy=false}
}
function pendingPos(){return !!native('fiscalStorage','get','pos-intent','')}
async function taxConfig(){const c=await context();return c.config.applicableTaxes}
window.FiscalLab={show,fiscalCheckout,recoverPos,pendingPos,taxConfig};
})();
