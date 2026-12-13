// Narrow declaration for the unchanged upstream MIT qrcode-generator.mjs.
// RM uses only automatic version, ECC M and ASCII byte payloads.
export function qrcode(typeNumber:0,errorCorrectionLevel:'M'):{
 addData(data:string,mode:'Byte'):void;
 make():void;
 getModuleCount():number;
 isDark(row:number,col:number):boolean;
};
