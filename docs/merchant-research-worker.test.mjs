import assert from "node:assert/strict";
import {readFile} from "node:fs/promises";
import {webcrypto,timingSafeEqual} from "node:crypto";
Object.defineProperty(globalThis,"crypto",{configurable:true,value:{subtle:{digest:webcrypto.subtle.digest.bind(webcrypto.subtle),timingSafeEqual:(a,b)=>timingSafeEqual(Buffer.from(a),Buffer.from(b))}}});
const src=await readFile(new URL("./merchant-research-worker.js",import.meta.url),"utf8");
const {default:worker}=await import("data:text/javascript;base64,"+Buffer.from(src).toString("base64"));
const env={APP_TOKEN:"test-token",GROQ_API_KEY:"mock",TAVILY_API_KEY:"mock"};
let calls=[], mode="match";
globalThis.fetch=async(url,opts)=>{
  const data=JSON.parse(opts.body); calls.push({url,data});
  if(mode==="failure")return new Response("upstream error",{status:429});
  if(url==="https://api.tavily.com/search"){
    return Response.json({results:[{title:"Example merchant",url:"https://example.com/business",content:"Example Berhad operates restaurants."}]});
  }
  assert.equal(data.model,"openai/gpt-oss-120b");
  return Response.json({choices:[{message:{content:JSON.stringify({category:"Food",confidence:0.92,sourceIds:mode==="unsupported"?[99]:[1]})}}]});
};
const run=(body,token="test-token",e=env)=>worker.fetch(new Request("https://worker.example/",{method:"POST",headers:{"x-app-token":token,"content-type":"application/json"},body:JSON.stringify(body)}),e);
assert.equal((await run({merchant:"Example Berhad"},"bad")).status,401);
assert.equal((await run({merchant:"Example Berhad"},"test-token",{})).status,503);
assert.equal((await run({merchant:"Example Berhad",amount:99})).status,400);
for(const merchant of ["Ali bin Ahmad","OTP 123456","Example Berhad 123456","transfer to Example Berhad","Ali Ahmad"]){
  assert.equal((await (await run({merchant})).json()).confidence,0);
}
assert.equal(calls.length,0);
let result=await (await run({merchant:"Example Berhad"})).json();
assert.equal(result.category,"Food");assert.deepEqual(result.sources,["https://example.com/business"]);assert.equal(calls.length,2);
assert.equal(calls[0].data.search_depth,"basic");
mode="unsupported";assert.equal((await (await run({merchant:"Example Berhad"})).json()).confidence,0);
mode="failure";assert.equal((await run({merchant:"Example Berhad"})).status,502);
console.log("Merchant Worker mock tests passed: authentication, privacy filtering, evidence, and upstream failure.");
