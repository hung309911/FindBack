import {createHandler} from './push.ts';
const all=Deno.env.get('SUPABASE_SECRET_KEYS');
const serverKey=all?JSON.parse(all).default:Deno.env.get('SUPABASE_SERVICE_ROLE_KEY');
if(!serverKey)throw Error('Server credentials unavailable');
const headers:Record<string,string>={'Content-Type':'application/json','apikey':serverKey};
if(!serverKey.startsWith('sb_secret_'))headers.Authorization='Bearer '+serverKey;
Deno.serve(createHandler(async(action,args={})=>{
 const response=await fetch(Deno.env.get('SUPABASE_URL')!+'/rest/v1/rpc/findback_push_server',{method:'POST',headers,body:JSON.stringify({action,args}),signal:AbortSignal.timeout(10000)});
 if(!response.ok)throw Error('Push storage unavailable');return await response.json();
}));
