/* Phase 1: Pure POS -> FDMS receipt draft mapping. No network or signing.
 * Prices and totals in POS storage are integer USD cents; quantities are
 * thousandths of a kg or unit. This module never marks a sale fiscalised.
 */
(function(root,factory){
  const api=factory();
  if(typeof module==='object'&&module.exports)module.exports=api;
  else root.LawnlinkFiscalDraft=api;
})(typeof globalThis!=='undefined'?globalThis:this,function(){
  'use strict';
  function fail(message){throw new Error(message)}
  function integer(value,min,label){
    if(!Number.isSafeInteger(value)||value<min)fail('Invalid '+label);
    return value;
  }
  function lineCents(price,qty){
    const product=price*qty;
    if(!Number.isSafeInteger(product)||product>Number.MAX_SAFE_INTEGER-500)fail('Line amount exceeds safe range');
    return Math.floor((product+500)/1000);
  }
  function buildSaleDraft(sale, taxBySku, applicableTaxes, invoiceNo){
    if(!sale||!Array.isArray(sale.items)||!sale.items.length)fail('Sale has no items');
    if(typeof invoiceNo!=='string'||!invoiceNo.trim()||invoiceNo.length>50)fail('Invalid fiscal invoice reference');
    if(!Array.isArray(applicableTaxes)||!applicableTaxes.length)fail('Load FDMS applicable taxes first');
    const total=integer(sale.total,1,'sale total');
    const cash=integer(sale.cash,total,'cash tendered');
    if(sale.change!==cash-total)fail('Cash/change mismatch');
    let sum=0;
    const lines=sale.items.map(item=>{
      if(!item||typeof item.sku!=='string'||!item.sku||typeof item.name!=='string'||!item.name.trim())fail('Invalid product');
      if(item.unit!=='kg'&&item.unit!=='each')fail('Unsupported unit for '+item.sku);
      const price=integer(item.price,1,'unit price');
      const qty=integer(item.qty,1,'quantity');
      if(item.unit==='each'&&qty%1000!==0)fail('Fractional item quantity');
      const mapping=taxBySku&&Object.prototype.hasOwnProperty.call(taxBySku,item.sku)?taxBySku[item.sku]:null;
      if(!mapping)fail('Missing tax mapping for '+item.sku);
      const taxId=integer(mapping.taxId,1,'tax ID');
      const tax=applicableTaxes.find(t=>t.taxID===taxId);
      if(!tax)fail('Tax ID not supplied by FDMS for '+item.sku);
      const percent=tax.taxPercent==null?null:tax.taxPercent;
      if(percent!==null&&(typeof percent!=='number'||!Number.isFinite(percent)||percent<0||percent>100))fail('Invalid FDMS tax percentage');
      const hsCode=mapping.hsCode;
      if((percent===null||percent===0||hsCode!=null)&&!/^\d{8}$/.test(typeof hsCode==='string'?hsCode:''))fail('Eight-digit HS code required for '+item.sku);
      const amount=lineCents(price,qty);
      if(amount<=0)fail('Line total must be positive');
      // SDK rounds price in cents multiplied by quantity. Never silently
      // issue an invoice whose rounding disagrees with the POS ledger.
      if(Math.round(price*(qty/1000))!==amount)fail('Weighted rounding mismatch for '+item.sku);
      sum=integer(sum+amount,1,'receipt subtotal');
      return {name:item.name,price:price/100,quantity:qty/1000,taxId,taxPercent:percent,...(hsCode?{hsCode}:{})};
    });
    if(sum!==total)fail('Fiscal receipt total does not match the POS sale');
    // JSON-compatible draft; call the SDK receiptInputFromJson or cents()
    // adapter before signing. Payments are net sale value, NOT cash tendered.
    return {receiptType:'FiscalInvoice',currency:'USD',invoiceNo,linesTaxInclusive:true,lines,payments:[{moneyType:'Cash',amount:total/100}]};
  }
  return {buildSaleDraft};
});
