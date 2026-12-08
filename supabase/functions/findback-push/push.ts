export interface Account {type:string;project_id:string;client_email:string;private_key:string}
export interface Config {account:Account;webhook:string}
export interface Job {id:string;lease:string;token:string;data:Record<string,string>;kind:string}
type Rpc=(action:string,args?:Record<string,unknown>)=>Promise<any>;
const bytes=new TextEncoder();
const b64=(data:Uint8Array)=>btoa(String.fromCharCode(...data)).replaceAll('+','-').replaceAll('/','_').replace(/=+$/,'');
const encode=(v:unknown)=>b64(bytes.encode(JSON.stringify(v)));
export function sameKey(a:string,b:string):boolean {if(a.length!==b.length)return false;let diff=0;for(let i=0;i<a.length;i++)diff|=a.charCodeAt(i)^b.charCodeAt(i);return diff===0;}
export function message(job:Job) {
 if(!job.token||job.token.length>4096||!job.data||job.data.type!=='findback.notification.v1'||Object.values(job.data).some(v=>typeof v!=='string'))throw Error('INVALID_PAYLOAD');
 return {token:job.token,data:job.data,android:{priority:'HIGH',restricted_package_name:'com.findback.app',ttl:'86400s'}};
}
export function failure(status:number,data:any):{outcome:string;code:string} {
 const detail=data?.error?.details?.find((v:any)=>v?.['@type']==='type.googleapis.com/google.firebase.fcm.v1.FcmError');
 const code=String(detail?.errorCode||data?.error?.status||'FCM_UNAVAILABLE').replace(/[^A-Z0-9_]/g,'').slice(0,80);
 if(code==='UNREGISTERED'||code==='SENDER_ID_MISMATCH'||status===400)return {outcome:'invalid',code};
 return {outcome:'retry',code};
}
export function createHandler(rpc:Rpc,options:{fetch?:typeof fetch;now?:()=>number;wait?:(ms:number)=>Promise<void>}={}) {
 const request=options.fetch||fetch,now=options.now||Date.now,wait=options.wait||((ms:number)=>new Promise<void>(resolve=>setTimeout(resolve,ms)));
 let savedConfig:Config|undefined,configUntil=0,accessToken='',accessUntil=0,oauthPending:Promise<string>|undefined;
 const config=async()=>{if(savedConfig&&configUntil>now())return savedConfig;const v=await rpc('config') as Config;if(!v?.account||v.account.type!=='service_account'||!/^[a-z0-9-]{4,64}$/.test(v.account.project_id)||!v.webhook)throw Error('NOT_CONFIGURED');savedConfig=v;configUntil=now()+60000;return v;};
 const access=async(account:Account,force=false):Promise<string>=>{
  if(!force&&accessToken&&accessUntil>now()+60000)return accessToken;
  if(oauthPending)return oauthPending;
  oauthPending=(async()=>{
   const t=Math.floor(now()/1000),head=encode({alg:'RS256',typ:'JWT'}),body=encode({iss:account.client_email,scope:'https://www.googleapis.com/auth/firebase.messaging',aud:'https://oauth2.googleapis.com/token',iat:t,exp:t+3600}),unsigned=head+'.'+body;
   const der=Uint8Array.from(atob(account.private_key.replace(/-----[^-]+-----/g,'').replace(/\s/g,'')),c=>c.charCodeAt(0));
   const key=await crypto.subtle.importKey('pkcs8',der,{name:'RSASSA-PKCS1-v1_5',hash:'SHA-256'},false,['sign']);
   const signature=await crypto.subtle.sign('RSASSA-PKCS1-v1_5',key,bytes.encode(unsigned));
   const response=await request('https://oauth2.googleapis.com/token',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams({grant_type:'urn:ietf:params:oauth:grant-type:jwt-bearer',assertion:unsigned+'.'+b64(new Uint8Array(signature))}),signal:AbortSignal.timeout(15000)});
   const data=await response.json();if(!response.ok||typeof data.access_token!=='string')throw Error('FCM_AUTH');
   accessToken=data.access_token;accessUntil=now()+Math.min(3600,Number(data.expires_in)||3600)*1000;return accessToken;
  })();try{return await oauthPending}finally{oauthPending=undefined;}
 };
 const send=async(account:Account,payload:unknown,validate=false)=>{
  const perform=(token:string)=>request(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`,{method:'POST',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify({validate_only:validate,message:payload}),signal:AbortSignal.timeout(15000)});
  let response=await perform(await access(account));
  if(response.status===401)response=await perform(await access(account,true));
  const data=await response.json();return {response,data};
 };
 return async(req:Request):Promise<Response>=>{
  const json=(v:unknown,status=200)=>Response.json(v,{status,headers:{'Cache-Control':'no-store'}});
  if(req.method!=='POST')return json({error:'METHOD_NOT_ALLOWED'},405);
  const supplied=req.headers.get('x-findback-push')||'';
  if(!/^[a-f0-9]{64}$/.test(supplied))return json({error:'UNAUTHORIZED'},401);
  try{
   const conf=await config();if(!sameKey(supplied,conf.webhook))return json({error:'UNAUTHORIZED'},401);
   const text=await req.text();if(text.length>1024)return json({error:'REQUEST_TOO_LARGE'},413);
   const input=JSON.parse(text);
   if(input.mode==='verify'){
    const {response}=await send(conf.account,{topic:'findback-credential-check',data:{kind:'credential_check'},android:{priority:'HIGH',restricted_package_name:'com.findback.app'}},true);
    return json({projectId:conf.account.project_id,credentialValid:response.ok,nonDelivering:true},response.ok?200:503);
   }
   if(input.mode!=='drain')return json({error:'INVALID_OPERATION'},400);
   const jobs=await rpc('claim') as Job[],counts={claimed:jobs.length,sent:0,retry:0,invalid:0};
   for(let offset=0;offset<jobs.length;offset+=5)await Promise.all(jobs.slice(offset,offset+5).map(async job=>{
    let outcome:{outcome:string;code:string};
    try{
     // The user has a moment to leave Settings before a requested push check arrives.
     if(job.kind==='check')await wait(Math.max(0,5000-(now()-Number(job.data.createdAt))));
     const {response,data}=await send(conf.account,message(job));outcome=response.ok?{outcome:'sent',code:''}:failure(response.status,data);
    }catch{outcome={outcome:'retry',code:'FCM_UNAVAILABLE'};}
    counts[outcome.outcome as 'sent'|'retry'|'invalid']++;
    await rpc('finish',{id:job.id,lease:job.lease,...outcome});
   }));
   await rpc('continue');return json(counts);
  }catch{return json({error:'PUSH_TEMPORARILY_UNAVAILABLE'},503);}
 };
}
