import assert from "node:assert/strict";
import {test} from "node:test";
import {constants,matcherIndex,authoredIndex} from "./rm_inventory_core.mjs";
test("exact route constants and method-specific matcher",()=>{
 const resolve=constants('public static final String BASE = "/api/v1"; public static final String ITEM = BASE + "/items/{id}";');
 assert.equal(resolve('ApiRoutes.ITEM + "/history"'),"/api/v1/items/{id}/history");
 assert.throws(()=>resolve("unresolved"));
 const rows=matcherIndex({"security.java":'a.requestMatchers(HttpMethod.GET, ApiRoutes.ITEM).authenticated(); a.requestMatchers(HttpMethod.POST, ApiRoutes.ITEM).permitAll();'},resolve);
 assert.equal(rows["GET /api/v1/items/{id}"][0].decision,"authenticated");
 assert.equal(rows["POST /api/v1/items/{id}"][0].decision,"permitAll");
});
test("recursive schema closure and nullable required distinction",()=>{
 const doc={components:{schemas:{A:{type:"object",properties:{child:{$ref:"#/components/schemas/B"}},required:["child"]},B:{type:"object",properties:{parent:{$ref:"#/components/schemas/A"},optional:{type:["string","null"]}}}}},paths:{"/x":{get:{operationId:"read",responses:{"200":{content:{"application/json":{schema:{$ref:"#/components/schemas/A"}}}}}}}}};
 const i=authoredIndex({"x.json":doc});
 assert.deepEqual(i.operations["GET /x"].schemaRefs,["x.json#/components/schemas/A","x.json#/components/schemas/B"]);
 assert.equal(i.schemas["x.json#/components/schemas/B"].fields[1].required,false);
 assert.throws(()=>authoredIndex({"x.json":doc,"y.json":doc}),/Duplicate authored route/);
 const broken=structuredClone(doc);delete broken.components.schemas.B;
 assert.throws(()=>authoredIndex({"x.json":broken}),/Unresolved schema ref/);
});
