begin;
-- Platform extensions only; no paid project, branch, or compute change.
create extension if not exists pg_net with schema extensions;
create extension if not exists pg_cron with schema pg_catalog;
create schema if not exists findback_push;
revoke all on schema findback_push from public,anon;
grant usage on schema findback_push to authenticated,service_role;
alter default privileges in schema findback_push revoke execute on functions from public;

create table findback_push.devices(
 id uuid primary key,user_id uuid not null references auth.users(id) on delete cascade,
 proof_hash text not null,token text not null,token_hash text not null unique,
 binding uuid not null,revision bigint not null check(revision>0),token_generation bigint not null default 0,
 session_id uuid not null,enabled boolean not null default true,
 updated_at timestamptz not null default now(),last_test_at timestamptz
);
create index fb_push_devices_user on findback_push.devices(user_id) where enabled;
create table findback_push.jobs(
 id bigint generated always as identity primary key,
 notification_id text not null,kind text not null default 'notice' check(kind in ('notice','check')),
 device_id uuid not null references findback_push.devices(id) on delete cascade,
 user_id uuid not null references auth.users(id) on delete cascade,binding uuid not null,
 state text not null default 'pending' check(state in ('pending','processing','sent','skipped','failed')),
 attempts integer not null default 0,next_attempt_at timestamptz not null default now(),
 lease uuid,lease_until timestamptz,claimed_token_hash text,error_code text,
 created_at timestamptz not null default now(),finished_at timestamptz,
 unique(notification_id,device_id,binding)
);
create index fb_push_jobs_due on findback_push.jobs(next_attempt_at,id) where state in ('pending','processing');
alter table findback_push.devices enable row level security;
alter table findback_push.jobs enable row level security;
revoke all on findback_push.devices,findback_push.jobs from public,anon,authenticated;

create function findback_push.wake() returns bigint language plpgsql security definer set search_path='' as $$
declare endpoint text;credential text;request_id bigint;
begin
 select decrypted_secret into endpoint from vault.decrypted_secrets where name='findback_push_url';
 select decrypted_secret into credential from vault.decrypted_secrets where name='findback_push_webhook_secret';
 if endpoint is null or credential is null then return null;end if;
 select net.http_post(url:=endpoint,headers:=jsonb_build_object('Content-Type','application/json','x-findback-push',credential),body:='{"mode":"drain"}'::jsonb,timeout_milliseconds:=60000) into request_id;
 return request_id;
exception when others then return null; -- The durable job remains available to retry.
end $$;

create function findback_push.device(action text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare u uuid=findback_private.require_active();a jsonb=coalesce(args,'{}');d findback_push.devices%rowtype;
 installation uuid;binding_id uuid;revision_n bigint;generation_n bigint;proof text;token_value text;proof_digest text;token_digest text;session_uuid uuid;note_id text;
begin
 installation=(a->>'device')::uuid;binding_id=(a->>'binding')::uuid;revision_n=(a->>'revision')::bigint;proof=coalesce(a->>'proof','');
 if installation is null or binding_id is null or revision_n is null or revision_n<1 or proof !~ '^[a-f0-9]{64}$' then raise exception 'Thông tin thiết bị không hợp lệ.' using errcode='22023';end if;
 proof_digest=encode(extensions.digest(proof,'sha256'),'hex');
 -- Serialize enrollment and revocation for this installation, including the first insert.
 perform pg_advisory_xact_lock(hashtextextended(installation::text,41));
 select * into d from findback_push.devices where id=installation for update;
 if found and d.proof_hash<>proof_digest then raise exception 'Không có quyền với thiết bị này.' using errcode='42501';end if;
 if action='unregister' then
  if d.id is not null and d.user_id=u and d.binding=binding_id and d.revision<=revision_n then
   update findback_push.devices set enabled=false,revision=revision_n,updated_at=now() where id=installation;
   update findback_push.jobs set state='skipped',finished_at=now(),error_code='DEVICE_DISABLED' where device_id=installation and binding=binding_id and state in ('pending','processing');
  end if;return jsonb_build_object('ok',true);
 end if;
 session_uuid=nullif(auth.jwt()->>'session_id','')::uuid;
 if session_uuid is null or not exists(select 1 from auth.sessions where id=session_uuid and user_id=u and (not_after is null or not_after>now())) then raise exception 'Phiên đăng nhập hết hạn.' using errcode='28000';end if;
 if action='register' then
  token_value=coalesce(a->>'token','');generation_n=coalesce((a->>'tokenGeneration')::bigint,0);
  if length(token_value) not between 30 and 4096 or token_value ~ '[[:space:]]' or generation_n<0 then raise exception 'Mã thông báo không hợp lệ.' using errcode='22023';end if;
  if d.id is not null and (d.revision>revision_n or (d.revision=revision_n and (d.user_id<>u or d.binding<>binding_id or d.token_generation>generation_n or not d.enabled))) then return jsonb_build_object('registered',false,'stale',true);end if;
  if (d.id is null or d.user_id<>u) and (select count(*) from findback_push.devices where user_id=u and enabled)>=10 then raise exception 'Đã đạt giới hạn thiết bị nhận thông báo.';end if;
  token_digest=encode(extensions.digest(token_value,'sha256'),'hex');
  if exists(select 1 from findback_push.devices where token_hash=token_digest and id<>installation) then raise exception 'Mã thông báo đã thuộc thiết bị khác.' using errcode='42501';end if;
  insert into findback_push.devices(id,user_id,proof_hash,token,token_hash,binding,revision,token_generation,session_id)
   values(installation,u,proof_digest,token_value,token_digest,binding_id,revision_n,generation_n,session_uuid)
   on conflict(id) do update set user_id=u,token=token_value,token_hash=token_digest,binding=binding_id,revision=revision_n,token_generation=generation_n,session_id=session_uuid,enabled=true,updated_at=now();
  update findback_push.jobs set state='skipped',finished_at=now(),error_code='BINDING_CHANGED' where device_id=installation and binding<>binding_id and state in ('pending','processing');
  return jsonb_build_object('registered',true);
 elsif action='check' then
  if d.id is null or d.user_id<>u or d.binding<>binding_id or d.revision<>revision_n or not d.enabled then raise exception 'Thiết bị chưa kết nối thông báo đẩy.' using errcode='42501';end if;
  if d.last_test_at>now()-interval '1 minute' then raise exception 'Chờ một phút trước khi thử lại.' using errcode='P0001';end if;
  update findback_push.devices set last_test_at=now() where id=installation;
  note_id='push-check-'||gen_random_uuid()::text;
  insert into findback_push.jobs(notification_id,kind,device_id,user_id,binding) values(note_id,'check',installation,u,binding_id);
  perform findback_push.wake();return jsonb_build_object('queued',true,'id',note_id);
 end if;
 raise exception 'Thao tác thiết bị không hợp lệ.' using errcode='22023';
end $$;
create function public.findback_push_device(action text,args jsonb default '{}') returns jsonb language sql security invoker set search_path='' as $$select findback_push.device(action,args)$$;
revoke all on function public.findback_push_device(text,jsonb) from public,anon;
grant execute on function public.findback_push_device(text,jsonb) to authenticated;
grant execute on function findback_push.device(text,jsonb) to authenticated;

create function findback_push.enqueue() returns trigger language plpgsql security definer set search_path='' as $$
declare n integer;
begin
 if new.collection<>'notifications' or coalesce((new.data->>'read')::boolean,false) then return new;end if;
 insert into findback_push.jobs(notification_id,device_id,user_id,binding)
  select new.id,d.id,d.user_id,d.binding from findback_push.devices d
  where d.enabled and d.user_id::text=new.data->>'userId' and findback_private.user_active(d.user_id)
  and exists(select 1 from auth.sessions s where s.id=d.session_id and s.user_id=d.user_id and (s.not_after is null or s.not_after>now()))
  on conflict(notification_id,device_id,binding) do nothing;
 get diagnostics n=row_count;if n>0 then perform findback_push.wake();end if;return new;
end $$;
create trigger fb_push_notification_insert after insert on public.fb_documents for each row when(new.collection='notifications') execute function findback_push.enqueue();

create function findback_push.server(action text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare a jsonb=coalesce(args,'{}');j findback_push.jobs%rowtype;d findback_push.devices%rowtype;note jsonb;payload jsonb;result jsonb='[]';new_lease uuid;route_value text;at_ms bigint;config jsonb;code text;outcome text;
begin
 if action='config' then
  select decrypted_secret::jsonb into config from vault.decrypted_secrets where name='findback_fcm_service_account';
  return jsonb_build_object('account',config,'webhook',(select decrypted_secret from vault.decrypted_secrets where name='findback_push_webhook_secret'));
 elsif action='claim' then
  for j in select * from findback_push.jobs where (state='pending' and next_attempt_at<=now()) or (state='processing' and lease_until<=now()) order by id limit 25 for update skip locked loop
   select * into d from findback_push.devices where id=j.device_id;
   note=null;
   if j.kind='notice' then select data into note from public.fb_documents where collection='notifications' and id=j.notification_id;end if;
   if d.id is null or not d.enabled or d.user_id<>j.user_id or d.binding<>j.binding or not findback_private.user_active(j.user_id)
    or not exists(select 1 from auth.sessions s where s.id=d.session_id and s.user_id=d.user_id and (s.not_after is null or s.not_after>now()))
    or j.created_at<now()-interval '1 day' or j.attempts>=6
    or (j.kind='notice' and (note is null or coalesce((note->>'read')::boolean,false) or note->>'userId'<>j.user_id::text)) then
    update findback_push.jobs set state='skipped',finished_at=now(),error_code='NO_LONGER_ELIGIBLE' where id=j.id;continue;
   end if;
   route_value=case when j.kind='check' then 'notifications' else coalesce(note->>'route','notifications') end;
   at_ms=case when j.kind='check' then (extract(epoch from j.created_at)*1000)::bigint else (note->>'createdAt')::bigint end;
   payload=jsonb_build_object('type','findback.notification.v1','id',j.notification_id,'userId',j.user_id::text,'binding',j.binding::text,'route',route_value,'createdAt',at_ms::text,
    'title',case when j.kind='check' then 'Thông báo đẩy FindBack' when route_value like 'chat/%' then 'Tin nhắn mới' else 'FindBack' end,
    'body',case when j.kind='check' then 'Điện thoại đã nhận được thông báo đẩy từ máy chủ.' when route_value like 'chat/%' then 'Bạn có tin nhắn mới. Mở FindBack để xem.' else 'Bạn có hoạt động mới. Mở FindBack để xem.' end);
   new_lease=gen_random_uuid();
   update findback_push.jobs set state='processing',attempts=attempts+1,lease=new_lease,lease_until=now()+interval '2 minutes',claimed_token_hash=d.token_hash where id=j.id;
   result=result||jsonb_build_array(jsonb_build_object('id',j.id::text,'lease',new_lease,'token',d.token,'data',payload,'kind',j.kind));
  end loop;return result;
 elsif action='finish' then
  select * into j from findback_push.jobs where id=(a->>'id')::bigint and lease=(a->>'lease')::uuid and state='processing' for update;
  if j.id is null then return jsonb_build_object('accepted',false);end if;
  outcome=a->>'outcome';code=left(coalesce(a->>'code',''),80);
  if outcome='sent' then update findback_push.jobs set state='sent',finished_at=now(),error_code=null where id=j.id;
  elsif outcome='invalid' then
   update findback_push.jobs set state='failed',finished_at=now(),error_code=code where id=j.id;
   if code in ('UNREGISTERED','SENDER_ID_MISMATCH') then update findback_push.devices set enabled=false where id=j.device_id and binding=j.binding and token_hash=j.claimed_token_hash;end if;
  elsif outcome='retry' then
   update findback_push.jobs set state=case when attempts>=6 then 'failed' else 'pending' end,next_attempt_at=now()+make_interval(secs=>least(3600,60*power(2,attempts-1))::integer),error_code=code,finished_at=case when attempts>=6 then now() else null end where id=j.id;
  else raise exception 'Invalid delivery outcome.' using errcode='22023';end if;
  return jsonb_build_object('accepted',true);
 elsif action='continue' then
  if exists(select 1 from findback_push.jobs where state='pending' and next_attempt_at<=now()) then perform findback_push.wake();end if;return jsonb_build_object('ok',true);
 end if;raise exception 'Invalid push operation.' using errcode='22023';
end $$;
create function public.findback_push_server(action text,args jsonb default '{}') returns jsonb language sql security invoker set search_path='' as $$select findback_push.server(action,args)$$;
revoke all on function public.findback_push_server(text,jsonb) from public,anon,authenticated;
grant execute on function public.findback_push_server(text,jsonb) to service_role;
grant execute on function findback_push.server(text,jsonb) to service_role;

create function findback_push.retry_due() returns void language plpgsql security definer set search_path='' as $$begin
 delete from findback_push.jobs where state in ('sent','skipped','failed') and created_at<now()-interval '7 days';
 delete from findback_push.devices where updated_at<now()-interval '90 days';
 if exists(select 1 from findback_push.jobs where (state='pending' and next_attempt_at<=now()) or (state='processing' and lease_until<=now())) then perform findback_push.wake();end if;
end $$;
revoke all on function findback_push.wake(),findback_push.enqueue(),findback_push.retry_due() from public,anon,authenticated;
-- No pending jobs are backfilled: historical notifications remain inside the app.
select cron.schedule('findback-push-retry','* * * * *','select findback_push.retry_due()');
commit;
