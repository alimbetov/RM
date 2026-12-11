import {readFileSync} from "node:fs";
import {reconcile} from "./rm_inventory_runtime_core.mjs";
const [snapshot,...files]=process.argv.slice(2);
if(!snapshot||!files.length)throw Error("Usage: node scripts/qualification/rm_inventory_runtime.mjs STATIC.json RUNTIME.json [RUNTIME.json ...]");
const read=p=>JSON.parse(readFileSync(p,"utf8"));
process.stdout.write(JSON.stringify(reconcile(read(snapshot),files.map(read)),null,2)+"\n");
