import {useEffect,useState} from 'react';
import {printableOfferQr} from '../printableQr';

export function PrintableOfferQr({reference}:{reference:string}){
 const [artifact,setArtifact]=useState<{url:string;count:number;size:number;path:string;download:string}|null>(null);
 useEffect(()=>{
   let download:string|null=null;
   try{const qr=printableOfferQr(new URL(window.location.href),reference);download=URL.createObjectURL(new Blob([qr.svg],{type:'image/svg+xml'}));setArtifact({...qr,download});}
   catch{setArtifact(null);}
   return()=>{if(download)URL.revokeObjectURL(download);};
 },[reference]);
 if(!artifact)return <p role="status">Печатный QR недоступен.</p>;
 return <section className="rm-qr-print" aria-label="Печатный QR квалификации"><h4>Печатный QR · только квалификация</h4>
   <svg role="img" aria-label="QR-код публичной тестовой карточки" viewBox={'0 0 '+artifact.size+' '+artifact.size} xmlns="http://www.w3.org/2000/svg"><rect width={artifact.size} height={artifact.size} fill="white"/><path d={artifact.path} fill="black" shapeRendering="crispEdges"/></svg>
   <p>Ссылка: <code>{artifact.url}</code></p><p>Не распространять среди клиентов: loopback HTTPS, production HOLD.</p>
   <a href={artifact.download} download="rm-qualification-offer-qr.svg">Скачать печатный SVG</a>
 </section>;
}
