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
for(const name of ['001_findback_schema.sql','002_cache_and_cleanup.sql','003_live_function_definitions.sql','004_function_permissions.sql','20261017125455_moderation_notifications.sql'])await db.exec(await readFile(new URL('../migrations/'+name,import.meta.url),'utf8'));
const admin='00000000-0000-4000-8000-000000000001',reporter='00000000-0000-4000-8000-000000000002',owner='00000000-0000-4000-8000-000000000003',other='00000000-0000-4000-8000-000000000004';
for(const uid of [admin,reporter,owner,other]){
 await db.query('insert into auth.users(id,email) values($1,$2)',[uid,uid+'@example.test']);
 await db.query("insert into public.fb_documents values('users',$1,$2)",[uid,JSON.stringify({id:uid,name:'Test member',email:'private@example.test'})]);
}
await db.query('insert into findback_private.admin_members(user_id) values($1)',[admin]);
const doc=async(c,id,data)=>db.query('insert into public.fb_documents values($1,$2,$3)',[c,id,JSON.stringify({id,...data})]);
await doc('items','item',{ownerId:owner,title:'Wallet',description:'Public description',status:'ACTIVE',type:'FOUND'});
await doc('private_details','item',{ownerId:owner,details:'SECRET OWNERSHIP EVIDENCE'});
await doc('chats','chat',{itemId:'item',participantIds:[reporter,owner]});
await doc('messages','message',{chatId:'chat',senderId:owner,text:'Please transfer money first.',kind:'TEXT',createdAt:1,participantIds:[reporter,owner]});
await db.query("insert into storage.objects(bucket_id,name,owner_id) values('findback-media',$1,$2)",['item_images/'+owner+'/item/photo.jpg',owner]);
async function as(uid,fn,role='authenticated'){
 await db.query("select set_config('request.jwt.claim.sub',$1,false)",[uid||'']);await db.exec('set role '+role);
 try{return await fn()}finally{await db.exec('reset role')}
}
const cmd=(action,args)=>scalar('select public.findback_command($1,$2)',[action,JSON.stringify(args)]);
const mod=(action,args={})=>scalar('select public.findback_admin($1,$2)',[action,JSON.stringify(args)]);
async function denied(fn,message,code){let error;try{await fn()}catch(e){error=e}check(error&&(!code||error.code===code),message)}
check(await as(admin,()=>scalar("select (public.findback_snapshot()->>'isAdmin')::boolean")),'Trusted admin is recognized');
check(!(await as(reporter,()=>scalar("select (public.findback_snapshot()->>'isAdmin')::boolean"))),'Ordinary user is not admin');
await denied(()=>as(reporter,()=>mod('list')),'Ordinary user cannot list reports','42501');
await denied(()=>as(null,()=>mod('list'),'anon'),'Anonymous caller cannot use admin RPC','42501');
await denied(()=>as(reporter,()=>db.query('select * from findback_private.admin_members')),'Membership table is private','42501');
await denied(()=>as(reporter,()=>db.query('insert into findback_private.admin_members(user_id) values($1)',[reporter])),'User cannot grant own membership','42501');
const r=await as(reporter,()=>cmd('report',{targetId:'item',reason:'Suspicious demand for a deposit',targetUserId:other}));
const detail=await as(admin,()=>mod('detail',{id:r.id}));
check(detail.targetUserId===owner,'Report target is resolved on server');
check(detail.context==='Public description'&&!JSON.stringify(detail).includes('SECRET OWNERSHIP'),'Private ownership evidence stays hidden');
check((await as(reporter,()=>cmd('report',{targetId:'item',reason:'Repeated report'}))).id===r.id,'Duplicate pending report is idempotent');
check((await as(admin,()=>mod('list'))).reports.length===1,'Admin list includes pending report');
check(await as(admin,()=>scalar("select count(*)::int from public.fb_documents where collection='notifications' and data->>'route'=$1",['admin/report/'+r.id]))===1,'Admin receives a report notification');
await denied(()=>as(reporter,()=>cmd('report',{targetId:'item',reason:'  '})),'Blank report reason is rejected');
await denied(()=>as(owner,()=>cmd('report',{targetId:'item',reason:'Self report'})),'Self reports are rejected');
await denied(()=>as(other,()=>cmd('report',{targetId:'chat',targetType:'CHAT',reason:'Unrelated chat'})),'Only chat participants can report the chat','42501');
const chat=await as(reporter,()=>cmd('report',{targetId:'chat',targetType:'CHAT',reason:'Deposit request in chat'}));
check((await as(admin,()=>mod('detail',{id:chat.id}))).messages.length===1,'Chat report preserves relevant text evidence');
await denied(()=>as(admin,()=>mod('decide',{id:r.id,decision:'BAN',note:' ',days:7})),'Ban requires a meaningful reason');
await denied(()=>as(admin,()=>mod('decide',{id:r.id,decision:'BAN',note:'Confirmed violation',days:1})),'Unsupported ban durations are rejected');
await as(admin,()=>mod('decide',{id:r.id,decision:'BAN',note:'Confirmed deposit fraud',days:7}));
check(!(await scalar('select findback_private.user_active($1)',[owner])),'Ban immediately makes target inactive');
await denied(()=>as(owner,()=>scalar('select public.findback_snapshot()')),'Existing session cannot snapshot after ban','PT403');
await denied(()=>as(owner,()=>cmd('favorite',{itemId:'item'})),'Existing session cannot send commands after ban','PT403');
check(await as(owner,()=>scalar('select count(*)::int from public.fb_documents'))===0,'RLS hides documents from banned session');
check(await as(owner,()=>scalar('select count(*)::int from storage.objects'))===0,'RLS hides media from banned session');
await denied(()=>db.query('select public.findback_ai_limit($1,$2,$3)',[owner,'matching',20]),'Banned account cannot consume AI','PT403');
await denied(()=>db.query('select public.findback_store_matches($1,$2)',[owner,'[]']),'Banned account cannot refresh matches','PT403');
check((await as(admin,()=>mod('list',{status:'ALL'}))).restrictions.length===1,'Active restriction appears in admin UI');
await denied(()=>as(admin,()=>mod('decide',{id:r.id,decision:'DISMISS',note:'Second review'})),'Already processed reports cannot be decided twice');
check(await as(reporter,()=>scalar("select count(*)::int from public.fb_documents where collection='notifications' and data->>'title'='Báo cáo đã được xem xét'"))===1,'Reporter receives decision notification');
await as(admin,()=>mod('unban',{userId:owner,note:'Appeal reviewed and approved'}));
check(await scalar('select findback_private.user_active($1)',[owner]),'Explicit unban restores access');
check(await scalar('select count(*)::int from findback_private.moderation_audit')===2,'Ban and unban are audited');
await db.query("update auth.users set banned_until=now()+interval '1 day' where id=$1",[owner]);
await denied(()=>as(owner,()=>scalar('select public.findback_access_check()')),'Native auth ban is also enforced','PT403');
await db.query('update auth.users set banned_until=null where id=$1',[owner]);
await as(admin,()=>mod('decide',{id:chat.id,decision:'DISMISS',note:'Insufficient evidence'}));
check((await as(admin,()=>mod('detail',{id:chat.id}))).status==='REJECTED','Dismissal closes report without banning');
check(await scalar('select findback_private.user_active($1)',[owner]),'Dismissal does not restrict target');
console.log(JSON.stringify({passed}));await db.close();
