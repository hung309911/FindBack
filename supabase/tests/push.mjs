// Isolated PostgreSQL regression tests. Never connects to the live project.
import {PGlite} from '@electric-sql/pglite';
import {readFile} from 'node:fs/promises';
import assert from 'node:assert/strict';
const db=new PGlite();let passed=0;
const check=(value,message)=>{assert.ok(value,message);passed++;console.log('PASS',message)};
const scalar=async(sql,args=[])=>Object.values((await db.query(sql,args)).rows[0])[0];
await db.exec(`create role anon;create role authenticated;create role service_role bypassrls;
 create schema auth;create table auth.users(id uuid primary key,email text,raw_user_meta_data jsonb default '{}',banned_until timestamptz);
 create function auth.uid() returns uuid language sql stable as $$select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid$$;
 grant usage on schema auth to authenticated,anon,service_role;grant execute on function auth.uid() to authenticated,anon,service_role;
 create schema storage;create table storage.buckets(id text primary key,name text,public boolean,file_size_limit bigint,allowed_mime_types text[]);
 create table storage.objects(id uuid primary key default gen_random_uuid(),bucket_id text,name text,owner_id text);
 alter table storage.objects enable row level security;grant usage on schema storage to authenticated;grant select,insert,update,delete on storage.objects to authenticated;
 create function storage.foldername(name text) returns text[] language sql immutable as $$select string_to_array(name,'/')$$;
 create schema vault;create table vault.decrypted_secrets(name text,decrypted_secret text);
 create function public.rls_auto_enable() returns void language sql as $$select$$;`);

await db.exec(`create table auth.sessions(id uuid primary key,user_id uuid references auth.users(id) on delete cascade,not_after timestamptz);
 create function auth.jwt() returns jsonb language sql stable as $$select coalesce(nullif(current_setting('request.jwt.claims',true),''),'{}')::jsonb$$;
 create schema extensions;
 -- Equality-compatible fixture; production uses pgcrypto SHA-256, not this MD5 stub.
 create function extensions.digest(text,text) returns bytea language sql immutable as $$select decode(md5($1),'hex')$$;
 insert into vault.decrypted_secrets values('findback_fcm_service_account','{"type":"service_account","project_id":"fixture-project"}'),('findback_push_webhook_secret','fixture-key'),('findback_push_url','https://example.invalid/push');
 create schema net;create table net.calls(id bigserial primary key,url text,headers jsonb,body jsonb);
 create function net.http_post(url text,body jsonb,headers jsonb,timeout_milliseconds integer) returns bigint language sql as $$insert into net.calls(url,headers,body) values($1,$3,$2) returning id$$;
 create schema cron;create function cron.schedule(text,text,text) returns bigint language sql as $$select 1::bigint$$;`);
for(const name of ['001_findback_schema.sql','002_cache_and_cleanup.sql','003_live_function_definitions.sql','004_function_permissions.sql','20261017125455_moderation_notifications.sql','20261018143819_instant_push.sql'])await db.exec((await readFile(new URL('../migrations/'+name,import.meta.url),'utf8')).replace(/^create extension[^;]+;$/gm,''));
const u1='10000000-0000-4000-8000-000000000001',u2='10000000-0000-4000-8000-000000000002',s1='20000000-0000-4000-8000-000000000001',s2='20000000-0000-4000-8000-000000000002',device='30000000-0000-4000-8000-000000000001',b1='40000000-0000-4000-8000-000000000001',b2='40000000-0000-4000-8000-000000000002';
for(const [u,s] of [[u1,s1],[u2,s2]]){await db.query('insert into auth.users(id,email) values($1,$2)',[u,u+'@example.invalid']);await db.query('insert into auth.sessions(id,user_id) values($1,$2)',[s,u]);}
async function as(uid,session,fn,role='authenticated'){
 await db.query("select set_config('request.jwt.claim.sub',$1,false)",[uid||'']);await db.query("select set_config('request.jwt.claims',$1,false)",[JSON.stringify({sub:uid,session_id:session})]);await db.exec('set role '+role);
 try{return await fn()}finally{await db.exec('reset role')}
}
const data=(extra={})=>({device,proof:'a'.repeat(64),binding:b1,revision:1,tokenGeneration:1,token:'fixture-token-'+ 'x'.repeat(80),...extra});
const op=(action,args)=>scalar('select public.findback_push_device($1,$2)',[action,JSON.stringify(args)]);
const server=(action,args={})=>as(null,null,()=>scalar('select public.findback_push_server($1,$2)',[action,JSON.stringify(args)]),'service_role');
async function denied(fn,m){let e;try{await fn()}catch(err){e=err}check(!!e,m)}
const count=()=>scalar('select count(*)::int from findback_push.jobs');
async function notice(id,user=u1,extra={}){await db.query("insert into public.fb_documents values('notifications',$1,$2)",[id,JSON.stringify({id,userId:user,title:'Server notice',body:'SECRET CHAT CONTENT',route:'chat/one',createdAt:Date.now(),read:false,...extra})]);}
await notice('history');check(await count()===0,'Historical notification has no device delivery');
await denied(()=>as(null,null,()=>op('register',data()),'anon'),'Anonymous callers cannot enroll devices');
check((await as(u1,s1,()=>op('register',data()))).registered,'Signed-in session enrolls a device');
check(!(await scalar('select proof_hash from findback_push.devices')).includes('a'.repeat(64)),'Device proof is stored hashed');
await denied(()=>as(u2,s2,()=>op('register',data({proof:'b'.repeat(64),revision:2,binding:b2}))),'Another account cannot take an installation without its proof');
await denied(()=>as(u1,s1,()=>op('register',data({device:'30000000-0000-4000-8000-000000000002'}))),'A token cannot be attached to another installation');
await denied(()=>as(u1,s1,()=>db.query('select token from findback_push.devices')),'Clients cannot read stored FCM tokens');
await denied(()=>as(u1,s1,()=>scalar("select public.findback_push_server('config')")),'Clients cannot read sender credential');
await denied(()=>as(null,null,()=>scalar("select public.findback_push_server('claim')"),'anon'),'Anonymous callers cannot dispatch pushes');
check((await server('config')).account.project_id==='fixture-project','Only backend can load sender configuration');
check(await count()===0,'Enrollment does not backfill old notifications');
await notice('one');check(await count()===1,'Notification insert enqueues recipient');check(await scalar('select count(*)::int from net.calls')===1,'Insert wakes worker asynchronously');
const first=(await server('claim'))[0];check(first.data.userId===u1&&first.data.binding===b1,'Payload binds user and current installation');check(!JSON.stringify(first.data).includes('SECRET CHAT CONTENT'),'Payload excludes private message text');
check((await server('claim')).length===0,'Leased delivery cannot be claimed twice');check(!(await server('finish',{id:first.id,lease:'50000000-0000-4000-8000-000000000001',outcome:'sent'})).accepted,'Wrong lease cannot acknowledge delivery');
await server('finish',{id:first.id,lease:first.lease,outcome:'retry',code:'UNAVAILABLE'});check((await server('claim')).length===0,'Transient errors back off');await db.exec("update findback_push.jobs set next_attempt_at=now()-interval '1 second' where notification_id='one'");
const retry=(await server('claim'))[0];check(retry.lease!==first.lease,'Retry gets new lease');await server('finish',{id:retry.id,lease:retry.lease,outcome:'sent'});check((await server('claim')).length===0,'Sent jobs are not replayed');
await notice('read-before-delivery');await db.exec("update public.fb_documents set data=data||'{\"read\":true}' where id='read-before-delivery'");check((await server('claim')).length===0,'Read notices are skipped');
await notice('old-binding');check((await as(u2,s2,()=>op('register',data({binding:b2,revision:3})))).registered,'Same installation switches account with proof');check(!(await as(u1,s1,()=>op('register',data()))).registered,'Late enrollment cannot restore previous account');check((await server('claim')).length===0,'Old binding pending delivery suppressed');
await notice('wrong-recipient',u1);check((await server('claim')).length===0,'Old account no longer targets device');await notice('second-user',u2);const second=(await server('claim'))[0];check(second.data.userId===u2,'New account receives own delivery');await server('finish',{id:second.id,lease:second.lease,outcome:'sent'});
await as(u2,s2,()=>op('unregister',data({binding:b2,revision:4})));check(!(await as(u2,s2,()=>op('register',data({binding:b2,revision:3})))).registered,'Late registration cannot undo opt-out');await notice('disabled',u2);check((await server('claim')).length===0,'Disabled devices receive no new jobs');
check((await as(u2,s2,()=>op('register',data({binding:b2,revision:5})))).registered,'Newer explicit enrollment re-enables');await notice('rotate',u2);const rotate=(await server('claim'))[0];await as(u2,s2,()=>op('register',data({binding:b2,revision:5,tokenGeneration:2,token:'replacement-'+ 'z'.repeat(80)})));await server('finish',{id:rotate.id,lease:rotate.lease,outcome:'invalid',code:'UNREGISTERED'});check(await scalar('select enabled from findback_push.devices'),'Old invalid-token response cannot disable refreshed token');
await notice('expired-session',u2);await db.query("update auth.sessions set not_after=now()-interval '1 second' where id=$1",[s2]);check((await server('claim')).length===0,'Expired session cannot receive');await denied(()=>as(u2,s2,()=>op('register',data({binding:b2,revision:6}))),'Expired session cannot register');await db.query('update auth.sessions set not_after=null where id=$1',[s2]);
await notice('banned',u2);await db.query("update auth.users set banned_until=now()+interval '1 day' where id=$1",[u2]);check((await server('claim')).length===0,'Banned account cannot receive');await db.query('update auth.users set banned_until=null where id=$1',[u2]);
const before=await scalar("select count(*)::int from public.fb_documents where collection='notifications'");check((await as(u2,s2,()=>op('check',data({binding:b2,revision:5})))).queued,'User can request own push check');await denied(()=>as(u2,s2,()=>op('check',data({binding:b2,revision:5}))),'Push check rate limited');check(before===await scalar("select count(*)::int from public.fb_documents where collection='notifications'"),'Check does not add in-app inbox records');const test=(await server('claim'))[0];check(test.kind==='check'&&test.data.route==='notifications','Check uses same bound delivery pipeline');
console.log(JSON.stringify({passed}));await db.close();
