import {qrcode} from './vendor/qrcode-generator.mjs';

export function qualificationOfferUrl(location:URL,reference:string):string{
 if(location.protocol!=='https:'||!['localhost','127.0.0.1','[::1]'].includes(location.hostname)||location.username||location.password||!(location.pathname.endsWith('/app/')||location.pathname.endsWith('/app/index.html'))||location.hash!=='#iam-qualification'||!/^[A-Za-z0-9_-]{32}$/.test(reference))throw Error('Qualification offer URL only');
 const url=new URL(location.href);url.search='';url.hash='#public-offer/'+reference;return url.href;
}

export function printableOfferQr(location:URL,reference:string){
 const url=qualificationOfferUrl(location,reference);
 const qr=qrcode(0,'M');qr.addData(url,'Byte');qr.make();
 const count=qr.getModuleCount(),size=count+8;
 let bits='',path='';
 for(let row=0;row<count;row++)for(let col=0;col<count;col++){
   const dark=qr.isDark(row,col);bits+=dark?'1':'0';
   if(dark)path+='M'+(col+4)+' '+(row+4)+'h1v1h-1z';
 }
 const svg='<svg xmlns="http://www.w3.org/2000/svg" width="45mm" height="50mm" viewBox="0 0 '+size+' '+(size+5)+'"><title>RM qualification offer QR</title><rect width="'+size+'" height="'+(size+5)+'" fill="white"/><path fill="black" shape-rendering="crispEdges" d="'+path+'"/><text x="'+size/2+'" y="'+(size+3)+'" text-anchor="middle" font-size="2.3" font-family="sans-serif" fill="black">QUALIFICATION ONLY</text></svg>';
 return {url,count,size,bits,path,svg};
}
