import {IamFailure} from './api/nativeIam.ts';
import type {Card} from './PublicOffer';

export function buyerQuoteDecision(shown:Card,current:Card|null):'same'|'changed'|'unavailable'{
 if(!current||!current.checkoutAllowed||current.itemKind!=='PRODUCT'||current.publicRef!==shown.publicRef||current.storeSlug!==shown.storeSlug||current.sku!==shown.sku||current.currency!==shown.currency||current.offerRowVersion<shown.offerRowVersion)return 'unavailable';
 return current.offerRowVersion!==shown.offerRowVersion||current.unitPrice!==shown.unitPrice||current.title!==shown.title?'changed':'same';
}
export function buyerPriceConflict(error:unknown):boolean{
 return error instanceof IamFailure&&error.kind==='conflict'&&error.status===409&&error.code==='PRICE_RECONFIRM_REQUIRED';
}
export function buyerQuoteTotal(price:number,quantity:number):string{
 const units=BigInt(Math.round(price*10000))*BigInt(quantity);
 const fraction=String(units%10000n).padStart(4,'0').replace(/0+$/,'');
 return String(units/10000n)+(fraction?'.'+fraction:'');
}
