begin;
create table if not exists findback_private.admin_members(user_id uuid primary key references auth.users(id) on delete cascade,active boolean not null default true,created_at timestamptz not null default now());
create table if not exists findback_private.account_restrictions(user_id uuid primary key references auth.users(id) on delete cascade,reason text not null,report_id text not null,created_by uuid references auth.users(id) on delete set null,created_at timestamptz not null default now(),expires_at timestamptz,revoked_at timestamptz);
create table if not exists findback_private.moderation_audit(id uuid primary key default gen_random_uuid(),actor_id uuid not null,target_id uuid,report_id text,decision text not null,note text not null,created_at timestamptz not null default now());
alter table findback_private.admin_members enable row level security;
alter table findback_private.account_restrictions enable row level security;
alter table findback_private.moderation_audit enable row level security;
revoke all on findback_private.admin_members,findback_private.account_restrictions,findback_private.moderation_audit from public,anon,authenticated;
grant all on findback_private.admin_members,findback_private.account_restrictions,findback_private.moderation_audit to service_role;
create index if not exists fb_reports_status on public.fb_documents ((data->>'status'),((data->>'createdAt')::bigint) desc) where collection='reports';
create or replace function findback_private.user_active(who uuid) returns boolean language sql stable security definer set search_path='' as $$
 select who is not null and exists(select 1 from auth.users where id=who and (banned_until is null or banned_until<=now())) and not exists(select 1 from findback_private.account_restrictions where user_id=who and revoked_at is null and (expires_at is null or expires_at>now()))
$$;
create or replace function findback_private.access_allowed() returns boolean language sql stable security definer set search_path='' as $$ select findback_private.user_active(auth.uid()) $$;
create or replace function findback_private.require_active() returns uuid language plpgsql stable security definer set search_path='' as $$ begin
 if auth.uid() is null then raise exception 'Vui lòng đăng nhập.' using errcode='28000';end if;
 if not findback_private.user_active(auth.uid()) then raise exception 'Tài khoản đang bị khóa hoặc không còn khả dụng. Vui lòng liên hệ quản trị viên.' using errcode='PT403';end if;return auth.uid();
end $$;
create or replace function findback_private.is_admin() returns boolean language sql stable security definer set search_path='' as $$ select findback_private.user_active(auth.uid()) and exists(select 1 from findback_private.admin_members where user_id=auth.uid() and active) $$;
create or replace function findback_private.require_admin() returns uuid language plpgsql stable security definer set search_path='' as $$ declare u uuid;begin
 u=findback_private.require_active();if not findback_private.is_admin() then raise exception 'Bạn không có quyền quản trị.' using errcode='42501';end if;return u;
end $$;
create or replace function public.findback_access_check() returns uuid language sql security invoker set search_path='' as $$ select findback_private.require_active() $$;
drop policy if exists fb_active_account on public.fb_documents;
create policy fb_active_account on public.fb_documents as restrictive for all to authenticated using ((select findback_private.access_allowed())) with check ((select findback_private.access_allowed()));
drop policy if exists fb_active_media on storage.objects;
create policy fb_active_media on storage.objects as restrictive for all to authenticated using (bucket_id<>'findback-media' or (select findback_private.access_allowed())) with check (bucket_id<>'findback-media' or (select findback_private.access_allowed()));

create or replace function findback_private.report(args jsonb) returns jsonb language plpgsql security definer set search_path='' as $$
declare u text=findback_private.require_active()::text;a jsonb=coalesce(args,'{}');k text;target text=a->>'targetId';kind text;owner text;d jsonb;title text;body text;report jsonb;n int;other text;nowms bigint=(extract(epoch from clock_timestamp())*1000)::bigint;
begin
 perform pg_advisory_xact_lock(hashtext('findback_pilot_commands'));
 body=findback_private.checktext(a->>'reason',3,1000);
 if target is null or target !~ '^[a-zA-Z0-9_-]{1,160}$' then raise exception 'Đối tượng báo cáo không hợp lệ.';end if;
 kind=coalesce(a->>'targetType',case when findback_private.getdoc('items',target) is not null then 'ITEM' else 'CHAT' end);
 if kind='ITEM' then d=findback_private.getdoc('items',target);owner=d->>'ownerId';title=d->>'title';
 elsif kind='CHAT' then
  d=findback_private.getdoc('chats',target);if d is null or not coalesce(d->'participantIds' ? u,false) then raise exception 'Bạn không tham gia cuộc trò chuyện này.' using errcode='42501';end if;
  select value into owner from jsonb_array_elements_text(d->'participantIds') where value<>u limit 1;title=coalesce(findback_private.getdoc('items',d->>'itemId')->>'title','Cuộc trò chuyện');
 else raise exception 'Loại báo cáo không hợp lệ.';end if;
 if owner is null or owner=u or not exists(select 1 from auth.users where id=owner::uuid) then raise exception 'Không thể báo cáo đối tượng này.';end if;
 select id into k from public.fb_documents where collection='reports' and data->>'authorId'=u and data->>'targetId'=target and data->>'status'='PENDING' limit 1;
 if k is not null then return jsonb_build_object('id',k);end if;
 insert into findback_private.usage values('report:'||u||':'||floor(extract(epoch from now())/3600),1,now()+interval '2 hours') on conflict(key) do update set count=usage.count+1 returning count into n;
 if n>10 then raise exception 'Bạn đã gửi nhiều báo cáo. Hãy thử lại sau.';end if;
 k=gen_random_uuid()::text;report=jsonb_build_object('id',k,'authorId',u,'targetId',target,'targetType',kind,'targetUserId',owner,'targetTitle',title,'reason',body,'createdAt',nowms,'status','PENDING');
 if kind='ITEM' then report=report||jsonb_build_object('context',left(coalesce(d->>'description',''),2000));
 else report=report||jsonb_build_object('messages',(select coalesce(jsonb_agg(jsonb_build_object('senderName',coalesce(findback_private.getdoc('users',data->>'senderId')->>'name','Thành viên'),'text',left(data->>'text',2000),'createdAt',data->'createdAt')),'[]') from (select data from public.fb_documents where collection='messages' and data->>'chatId'=target and data->>'kind'='TEXT' and data->'participantIds' ? u order by (data->>'createdAt')::bigint desc limit 20) q));end if;
 perform findback_private.putdoc('reports',k,report);
 for other in select user_id::text from findback_private.admin_members where active and findback_private.user_active(user_id) loop perform findback_private.note(other,'Báo cáo cần duyệt','Có báo cáo mới cần bạn xem xét.','admin/report/'||k);end loop;
 return jsonb_build_object('id',k);
end $$;

create or replace function findback_private.admin(action text,args jsonb) returns jsonb language plpgsql security definer set search_path='' as $$
declare u uuid=findback_private.require_admin();a jsonb=coalesce(args,'{}');k text;d jsonb;owner uuid;note text;decision text;days int;expiry timestamptz;offset_n int;list jsonb;restrictions jsonb;status text;nowms bigint=(extract(epoch from clock_timestamp())*1000)::bigint;
begin
 if action='list' then
  status=coalesce(a->>'status','PENDING');offset_n=coalesce((a->>'offset')::int,0);
  if status not in ('PENDING','RESOLVED','REJECTED','ALL') or offset_n not between 0 and 100000 then raise exception 'Bộ lọc không hợp lệ.';end if;
  select coalesce(jsonb_agg(data),'[]') into list from (select data||jsonb_build_object('authorName',coalesce(findback_private.getdoc('users',data->>'authorId')->>'name','Thành viên'),'targetName',coalesce(findback_private.getdoc('users',data->>'targetUserId')->>'name','Thành viên')) as data from public.fb_documents where collection='reports' and (status='ALL' or data->>'status'=status) order by (data->>'createdAt')::bigint desc,id limit 50 offset offset_n) q;
  select coalesce(jsonb_agg(jsonb_build_object('userId',user_id,'name',coalesce(findback_private.getdoc('users',user_id::text)->>'name','Thành viên'),'reason',reason,'createdAt',(extract(epoch from created_at)*1000)::bigint,'expiresAt',coalesce((extract(epoch from expires_at)*1000)::bigint,0))),'[]') into restrictions from (select * from findback_private.account_restrictions where revoked_at is null and (expires_at is null or expires_at>now()) order by created_at desc limit 100) q;
  return jsonb_build_object('reports',list,'restrictions',restrictions,'hasMore',exists(select 1 from public.fb_documents where collection='reports' and (status='ALL' or data->>'status'=status) offset offset_n+50 limit 1));
 elsif action='detail' then
  d=findback_private.getdoc('reports',a->>'id');if d is null then raise exception 'Không tìm thấy báo cáo.';end if;
  return d||jsonb_build_object('authorName',coalesce(findback_private.getdoc('users',d->>'authorId')->>'name','Thành viên'),'targetName',coalesce(findback_private.getdoc('users',d->>'targetUserId')->>'name','Thành viên'));
 elsif action='decide' then
  perform pg_advisory_xact_lock(hashtext('findback_pilot_commands'));
  k=a->>'id';select data into d from public.fb_documents where collection='reports' and id=k for update;
  if d is null or d->>'status'<>'PENDING' then raise exception 'Báo cáo đã xử lý hoặc không còn tồn tại.';end if;
  note=findback_private.checktext(a->>'note',3,1000);decision=a->>'decision';if decision is null or decision not in ('DISMISS','CONFIRM','BAN') then raise exception 'Quyết định không hợp lệ.';end if;
  owner=nullif(d->>'targetUserId','')::uuid;
  if decision='BAN' then
   days=coalesce((a->>'days')::int,7);if days not in (0,7,30) then raise exception 'Thời hạn khóa không hợp lệ.';end if;
   if owner is null or owner=u or exists(select 1 from findback_private.admin_members where user_id=owner and active) or not exists(select 1 from auth.users where id=owner) then raise exception 'Không thể khóa tài khoản này.';end if;
   expiry=case when days=0 then null else now()+make_interval(days=>days) end;
   insert into findback_private.account_restrictions(user_id,reason,report_id,created_by,expires_at) values(owner,note,k,u,expiry) on conflict(user_id) do update set reason=excluded.reason,report_id=excluded.report_id,created_by=excluded.created_by,created_at=now(),expires_at=excluded.expires_at,revoked_at=null;
  end if;
  d=d||jsonb_build_object('status',case when decision='DISMISS' then 'REJECTED' else 'RESOLVED' end,'decision',decision,'adminNote',note,'resolvedAt',nowms,'resolvedBy',u::text);perform findback_private.putdoc('reports',k,d);
  insert into findback_private.moderation_audit(actor_id,target_id,report_id,decision,note) values(u,owner,k,decision,note);
  perform findback_private.note(d->>'authorId','Báo cáo đã được xem xét',case when decision='DISMISS' then 'Chưa đủ cơ sở xác nhận vi phạm. ' else 'Quản trị viên đã xử lý báo cáo. ' end||left(note,240),'notifications');return jsonb_build_object('ok',true);
 elsif action='unban' then
  perform pg_advisory_xact_lock(hashtext('findback_pilot_commands'));owner=(a->>'userId')::uuid;note=findback_private.checktext(a->>'note',3,1000);
  update findback_private.account_restrictions set revoked_at=now() where user_id=owner and revoked_at is null returning report_id into k;
  if not found then raise exception 'Tài khoản không còn bị khóa.';end if;
  insert into findback_private.moderation_audit(actor_id,target_id,report_id,decision,note) values(u,owner,k,'UNBAN',note);return jsonb_build_object('ok',true);
 end if;raise exception 'Thao tác quản trị không hợp lệ.';
end $$;
create or replace function public.findback_admin(action text,args jsonb default '{}') returns jsonb language sql security invoker set search_path='' as $$ select findback_private.admin(action,args) $$;

CREATE OR REPLACE FUNCTION findback_private.command(action text, args jsonb)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare u text=auth.uid()::text; nowms bigint=(extract(epoch from clock_timestamp())*1000)::bigint; k text; itemid text; other text; body text; kind text; d jsonb; it jsonb; p jsonb; x jsonb; list jsonb; approved boolean; stars int; n int; owner text; a jsonb=coalesce(args,'{}'::jsonb); authuser auth.users%rowtype;
begin
 perform findback_private.require_active();
 if action='report' then return findback_private.report(args);end if;
 if u is null then raise exception 'Vui lòng đăng nhập.' using errcode='28000';end if;
 select * into authuser from auth.users where id=u::uuid;
 if authuser.id is null or authuser.banned_until>now() then raise exception 'Tài khoản không khả dụng.';end if;
 perform pg_advisory_xact_lock(hashtext('findback_pilot_commands'));delete from findback_private.usage where expires_at<now();delete from findback_private.ai_cache where expires_at<now();
 insert into findback_private.usage values('command:'||u||':'||floor(extract(epoch from now())/60),1,now()+interval '2 minutes') on conflict(key) do update set count=usage.count+1 returning count into n;
 if n>100 then raise exception 'Bạn thao tác quá nhanh. Hãy thử lại sau.';end if;
 if action='ensureUser' then
  d=findback_private.getdoc('users',u);
  if d is null then d=jsonb_build_object('id',u,'name',coalesce(nullif(authuser.raw_user_meta_data->>'name',''),'Thành viên'),'email',authuser.email,'avatarUrl','','trustScore',20,'rating',0,'reviewCount',0,'successfulReturns',0,'itemsProtected',0,'matchesResolved',0,'createdAt',nowms,'isVerified',false,'status','ACTIVE');perform findback_private.putdoc('users',u,d); end if;
  return d;
 end if;
 d=findback_private.getdoc('users',u);if d is null then raise exception 'Đăng nhập lại để tạo hồ sơ.';end if;
 case action
 when 'publish' then
  k=a->>'id';if k is null or k !~ '^[a-zA-Z0-9_-]{1,100}$' then raise exception 'Mã bài đăng không hợp lệ.';end if;
  if findback_private.getdoc('items',k) is not null then raise exception 'Bài đăng đã tồn tại.';end if;
  perform findback_private.checktext(a->>'title',3,100);perform findback_private.checktext(a->>'description',10,2000);perform findback_private.checktext(a->>'locationName',2,150);
  perform findback_private.checktext(a->>'brand',0,80);perform findback_private.checktext(a->>'color',0,60);perform findback_private.checktext(a->>'reward',0,120);perform findback_private.checktext(a->>'privateDetails',0,1000);
  if jsonb_typeof(a->'type') is distinct from 'string' or jsonb_typeof(a->'category') is distinct from 'string' or jsonb_typeof(a->'latitude') is distinct from 'number' or jsonb_typeof(a->'longitude') is distinct from 'number' or jsonb_typeof(a->'date') is distinct from 'number' or jsonb_typeof(a->'matchEnabled') is distinct from 'boolean' or jsonb_typeof(a->'aiImageMatching') is distinct from 'boolean' then raise exception 'Thiếu loại, ngày, vị trí hoặc thiết lập ghép đồ.';end if;
  if a->>'type' not in ('LOST','FOUND') or a->>'category' not in ('Electronics','Phone','Laptop','Headphones','Wallet','Bag','Keys','Documents','Student ID','Pet','Clothing','Accessories','Others') then raise exception 'Loại hoặc danh mục không hợp lệ.';end if;
  if (a->>'latitude')::numeric not between -90 and 90 or (a->>'longitude')::numeric not between -180 and 180 or (a->>'date')::bigint not between 1 and nowms+300000 then raise exception 'Vị trí hoặc ngày không hợp lệ.';end if;
  perform findback_private.checkmedia(a->'images','item_images/'||u||'/'||k||'/');
  it=jsonb_build_object('id',k,'ownerId',u,'type',a->>'type','category',a->>'category','title',trim(a->>'title'),'description',trim(a->>'description'),'brand',trim(a->>'brand'),'color',trim(a->>'color'),'reward',trim(a->>'reward'),'images',a->'images','matchEnabled',a->'matchEnabled','aiImageMatching',a->'aiImageMatching','locationName',trim(a->>'locationName'),'createdAt',nowms,'lostOrFoundDate',(a->>'date')::bigint,'status','ACTIVE','latitude',round((a->>'latitude')::numeric,3),'longitude',round((a->>'longitude')::numeric,3));
  perform findback_private.putdoc('items',k,it);perform findback_private.putdoc('private_details',k,jsonb_build_object('itemId',k,'ownerId',u,'details',trim(a->>'privateDetails'),'latitude',a->'latitude','longitude',a->'longitude'));
  return jsonb_build_object('id',k);
 when 'favorite','block' then
  k=case when action='favorite' then a->>'itemId' else a->>'id' end;
  if k is null or k=u then raise exception 'Đối tượng không hợp lệ.';end if;
  if action='favorite' and findback_private.getdoc('items',k) is null then raise exception 'Không tìm thấy bài đăng.';end if;
  p=coalesce(findback_private.getdoc('preferences',u),'{}');kind=case when action='favorite' then 'favorites' else 'blocked' end;list=coalesce(p->kind,'[]');
  if (action='favorite' and list ? k) or (action='block' and (a->>'blocked')::boolean=false) then select coalesce(jsonb_agg(value),'[]') into list from jsonb_array_elements(list) where value<>to_jsonb(k);else if not list ? k then list=list||to_jsonb(k);end if;end if;
  if jsonb_array_length(list)>500 then raise exception 'Danh sách đã đạt giới hạn.';end if;
  perform findback_private.putdoc('preferences',u,p||jsonb_build_object(kind,list));
 when 'claim' then
  k=a->>'id';if k is null or k !~ '^[a-zA-Z0-9_-]{1,100}$' then raise exception 'Mã yêu cầu không hợp lệ.';end if;itemid=a->>'itemId';it=findback_private.getdoc('items',itemid);body=findback_private.checktext(a->>'answers',10,2000);
  if it is null or it->>'type'<>'FOUND' or it->>'ownerId'=u or it->>'status' not in ('ACTIVE','MATCHED') or findback_private.blocked(u,it->>'ownerId') then raise exception 'Không thể nhận món đồ này.';end if;
  if exists(select 1 from public.fb_documents where collection='claims' and data->>'itemId'=itemid and data->>'claimantId'=u and data->>'status'<>'REJECTED') then raise exception 'Bạn đã gửi yêu cầu nhận đồ.';end if;
  perform findback_private.checkmedia(a->'proofImages','claim_evidence/'||u||'/'||k||'/');
  x=jsonb_build_object('id',k,'itemId',itemid,'claimantId',u,'finderId',it->>'ownerId','answers',body,'proofImages',a->'proofImages','verificationScore',null,'status','PENDING','createdAt',nowms,'finderConfirmed',false,'ownerConfirmed',false,'participantIds',jsonb_build_array(u,it->>'ownerId'));
  insert into public.fb_documents values('claims',k,x);perform findback_private.note(it->>'ownerId','Yêu cầu nhận đồ mới','Hãy kiểm tra bằng chứng.','verification/'||k);return jsonb_build_object('id',k);
 when 'reviewClaim' then
  k=a->>'id';x=findback_private.getdoc('claims',k);approved=(a->>'approve')::boolean;if approved is null then raise exception 'Thiếu quyết định duyệt.';end if;it=findback_private.getdoc('items',x->>'itemId');
  if x is null or x->>'finderId'<>u or x->>'status' not in ('PENDING','UNDER_REVIEW') or it->>'status' not in ('ACTIVE','MATCHED') or findback_private.blocked(u,x->>'claimantId') then raise exception 'Không thể duyệt yêu cầu này.';end if;
  perform findback_private.putdoc('claims',k,x||jsonb_build_object('status',case when approved then 'APPROVED' else 'REJECTED' end));
  if approved then
   perform findback_private.putdoc('items',x->>'itemId',it||'{"status":"CLAIMED"}');delete from public.fb_documents where collection='matches' and (data->>'lostId'=x->>'itemId' or data->>'foundId'=x->>'itemId');
   update public.fb_documents set data=data||'{"status":"REJECTED"}' where collection='claims' and id<>k and data->>'itemId'=x->>'itemId' and data->>'status' in ('PENDING','UNDER_REVIEW');
  end if;perform findback_private.note(x->>'claimantId',case when approved then 'Yêu cầu được chấp nhận' else 'Yêu cầu bị từ chối' end,'Mở yêu cầu để xem chi tiết.','verification/'||k);
 when 'openChat' then return jsonb_build_object('id',findback_private.openchat(u,a->>'itemId',a->>'otherId'));
 when 'sendMessage','readChat' then
  k=a->>'chatId';x=findback_private.getdoc('chats',k);if x is null or not x->'participantIds' ? u then raise exception 'Bạn không tham gia cuộc trò chuyện này.';end if;
  if action='readChat' then perform findback_private.putdoc('chats',k,jsonb_set(jsonb_set(x,array['unreadCounts',u],'0'),array['lastReadAt',u],to_jsonb(nowms)));return '{}';end if;
  select value into other from jsonb_array_elements_text(x->'participantIds') where value<>u limit 1;
  if findback_private.blocked(u,other) then raise exception 'Không thể gửi tin nhắn.';end if;
  body=findback_private.checktext(a->>'text',1,2000);kind=a->>'kind';if kind is null or kind not in ('TEXT','IMAGE','LOCATION','ITEM','SAFE_POINT') then raise exception 'Loại tin nhắn không hợp lệ.';end if;
  if kind='IMAGE' then perform findback_private.checkmedia(jsonb_build_array(body),'chat_images/'||k||'/'||u||'/');end if;
  if kind='ITEM' and body<>x->>'itemId' then raise exception 'Chỉ chia sẻ bài đăng trong cuộc trò chuyện này.';end if;
  if kind='LOCATION' then if body !~ '^[-0-9.]+, *[-0-9.]+$' or split_part(body,',',1)::numeric not between -90 and 90 or trim(split_part(body,',',2))::numeric not between -180 and 180 then raise exception 'Vị trí không hợp lệ.';end if;end if;
  itemid=gen_random_uuid()::text;perform findback_private.putdoc('messages',itemid,jsonb_build_object('id',itemid,'chatId',k,'senderId',u,'text',body,'kind',kind,'createdAt',nowms,'participantIds',x->'participantIds'));
  x=x||jsonb_build_object('lastMessage',case when kind='TEXT' then body else lower(kind) end,'updatedAt',nowms);x=jsonb_set(x,array['unreadCounts',other],to_jsonb(coalesce((x->'unreadCounts'->>other)::int,0)+1));perform findback_private.putdoc('chats',k,x);perform findback_private.note(other,'Tin nhắn mới','Bạn có tin nhắn FindBack mới.','chat/'||k);
 when 'confirmReturn' then
  k=a->>'id';x=findback_private.getdoc('claims',k);
  if x is null or not x->'participantIds' ? u or x->>'status' not in ('APPROVED','COMPLETED') then raise exception 'Yêu cầu chưa được chấp nhận.';end if;
  if x->>'status'='COMPLETED' then return '{}';end if;
  if x->>'finderId'=u then x=x||'{"finderConfirmed":true}';perform findback_private.note(x->>'claimantId','Xác nhận đã nhận đồ','Chỉ xác nhận khi đã nhận được đồ.','verification/'||k);
  else
   if coalesce((x->>'finderConfirmed')::boolean,false)=false then raise exception 'Chờ người nhặt xác nhận bàn giao.';end if;
   x=x||'{"ownerConfirmed":true,"status":"COMPLETED"}';it=findback_private.getdoc('items',x->>'itemId');perform findback_private.putdoc('items',x->>'itemId',it||'{"status":"RETURNED"}');
   for other in select jsonb_array_elements_text(x->'participantIds') loop p=findback_private.getdoc('users',other);p=p||jsonb_build_object('successfulReturns',(p->>'successfulReturns')::int+1,'matchesResolved',(p->>'matchesResolved')::int+1,'trustScore',least(100,(p->>'trustScore')::int+2));perform findback_private.putdoc('users',other,p);end loop;
  end if;perform findback_private.putdoc('claims',k,x);
 when 'reviewReturn' then
  k=a->>'id';x=findback_private.getdoc('claims',k);stars=(a->>'stars')::int;body=findback_private.checktext(a->>'comment',0,1000);
  if x is null or not x->'participantIds' ? u or x->>'status'<>'COMPLETED' or stars is null or stars not between 1 and 5 then raise exception 'Hoàn tất trả đồ trước khi đánh giá.';end if;
  select value into other from jsonb_array_elements_text(x->'participantIds') where value<>u limit 1;itemid=md5(k||':'||u);
  if findback_private.getdoc('reviews',itemid) is not null then raise exception 'Bạn đã đánh giá.';end if;
  perform findback_private.putdoc('reviews',itemid,jsonb_build_object('id',itemid,'claimId',k,'authorId',u,'recipientId',other,'stars',stars,'comment',body));p=findback_private.getdoc('users',other);n=(p->>'reviewCount')::int;
  perform findback_private.putdoc('users',other,p||jsonb_build_object('rating',((p->>'rating')::numeric*n+stars)/(n+1),'reviewCount',n+1,'trustScore',least(100,(p->>'trustScore')::int+case when stars>=4 then 1 else 0 end)));
 when 'addProtected' then
  if a->>'category' is null or a->>'category' not in ('Electronics','Phone','Laptop','Headphones','Wallet','Bag','Keys','Documents','Student ID','Pet','Clothing','Accessories','Others') then raise exception 'Danh mục không hợp lệ.';end if;
  body=findback_private.checktext(a->>'title',2,100);perform findback_private.checktext(a->>'place',0,100);if (d->>'itemsProtected')::int>=100 then raise exception 'Tối đa 100 thẻ QR.';end if;
  k=gen_random_uuid()::text;itemid=gen_random_uuid()::text;perform findback_private.putdoc('protected_items',k,jsonb_build_object('id',k,'ownerId',u,'title',body,'category',a->>'category','place',a->>'place','token',itemid,'createdAt',nowms));perform findback_private.putdoc('users',u,d||jsonb_build_object('itemsProtected',(d->>'itemsProtected')::int+1));return jsonb_build_object('id',k);
 when 'removeProtected' then
  k=a->>'id';x=findback_private.getdoc('protected_items',k);if x is null or x->>'ownerId'<>u then raise exception 'Bạn không sở hữu thẻ này.';end if;
  delete from public.fb_documents where collection='protected_items' and id=k;perform findback_private.putdoc('users',u,d||jsonb_build_object('itemsProtected',greatest(0,(d->>'itemsProtected')::int-1)));
 when 'scanTag' then
  select data into x from public.fb_documents where collection='protected_items' and data->>'token'=a->>'token';if x is null then raise exception 'Không tìm thấy thẻ QR.';end if;
  k=findback_private.openchat(u,x->>'id',x->>'ownerId');perform findback_private.note(x->>'ownerId','Thẻ QR được quét','Người nhặt đã mở cuộc trò chuyện.','chat/'||k);return jsonb_build_object('id',k);
 when 'readNotifications' then update public.fb_documents set data=data||'{"read":true}' where collection='notifications' and data->>'userId'=u;
 when 'profile' then
  body=findback_private.checktext(a->>'name',2,80);if coalesce(a->>'avatarUrl','')<>'' then perform findback_private.checkmedia(jsonb_build_array(a->>'avatarUrl'),'avatars/'||u||'/');end if;
  perform findback_private.putdoc('users',u,d||jsonb_build_object('name',body,'avatarUrl',coalesce(a->>'avatarUrl','')));
 when 'closeItem' then
  k=a->>'id';it=findback_private.getdoc('items',k);if it is null or it->>'ownerId'<>u or it->>'status' not in ('ACTIVE','MATCHED') then raise exception 'Không thể đóng bài đăng này.';end if;
  perform findback_private.putdoc('items',k,it||'{"status":"CLOSED"}');delete from public.fb_documents where collection='matches' and (data->>'lostId'=k or data->>'foundId'=k);update public.fb_documents set data=data||'{"status":"REJECTED"}' where collection='claims' and data->>'itemId'=k and data->>'status' in ('PENDING','UNDER_REVIEW');
 else raise exception 'Chức năng không hợp lệ.';
 end case;return '{}';
end $function$
;
CREATE OR REPLACE FUNCTION findback_private.snapshot()
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$ declare u text=auth.uid()::text;result jsonb;begin
 perform findback_private.require_active();
 if u is null then raise exception 'Vui lòng đăng nhập.';end if;
 select jsonb_build_object('ready',true,'currentUserId',u,'isAdmin',findback_private.is_admin(),
 'users',(select coalesce(jsonb_agg(case when id=u then data else data-'email'-'phoneOptional' end),'[]') from (select id,data from public.fb_documents where collection='users' limit 300) q),
 'items',(select coalesce(jsonb_agg(data),'[]') from (select data from public.fb_documents where collection='items' order by (data->>'createdAt')::bigint desc limit 300) q),
 'matches',(select coalesce(jsonb_agg(data),'[]') from (select data from public.fb_documents where collection='matches' and data->'participantIds' ? u limit 200) q),
 'claims',(select coalesce(jsonb_agg(data),'[]') from (select data from public.fb_documents where collection='claims' and data->'participantIds' ? u limit 200) q),
 'chats',(select coalesce(jsonb_agg(data),'[]') from (select data from public.fb_documents where collection='chats' and data->'participantIds' ? u order by (data->>'updatedAt')::bigint desc limit 100) q),
 'messages',(select coalesce(jsonb_agg(data),'[]') from (select data from public.fb_documents where collection='messages' and data->'participantIds' ? u order by (data->>'createdAt')::bigint desc limit 300) q),
 'protectedItems',(select coalesce(jsonb_agg(data),'[]') from public.fb_documents where collection='protected_items' and data->>'ownerId'=u),
 'notifications',(select coalesce(jsonb_agg(data),'[]') from (select data from public.fb_documents where collection='notifications' and data->>'userId'=u order by (data->>'createdAt')::bigint desc limit 200) q),
 'favorites',jsonb_build_object(u,coalesce(findback_private.getdoc('preferences',u)->'favorites','[]')),
 'blocked',jsonb_build_object(u,coalesce(findback_private.getdoc('preferences',u)->'blocked','[]')),
 'reviews',(select coalesce(jsonb_agg(data),'[]') from public.fb_documents where collection='reviews' and data->>'authorId'=u),
 'reports',(select coalesce(jsonb_agg(data),'[]') from public.fb_documents where collection='reports' and data->>'authorId'=u)) into result;return result;
end $function$
;
CREATE OR REPLACE FUNCTION findback_private.can_read_media(path text)
 RETURNS boolean
 LANGUAGE plpgsql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$ declare u text=auth.uid()::text; parts text[]=string_to_array(path,'/');begin
 if not findback_private.access_allowed() then return false;end if;
 if parts[1] in ('avatars','ai_inputs','item_images','claim_evidence') and parts[2]=u then return true;end if;
 if parts[1]='avatars' then return true;end if;
 if parts[1]='item_images' then return exists(select 1 from public.fb_documents where collection='items' and data->'images' ? ('sb://findback-media/'||path));end if;
 if parts[1]='claim_evidence' then return coalesce(findback_private.getdoc('claims',parts[3])->'participantIds' ? u,false);end if;
 if parts[1]='chat_images' then return coalesce(findback_private.getdoc('chats',parts[2])->'participantIds' ? u,false);end if;
 return false;end $function$
;
CREATE OR REPLACE FUNCTION public.findback_ai_limit(user_id uuid, mode text, max_calls integer)
 RETURNS void
 LANGUAGE plpgsql
 SET search_path TO ''
AS $function$ declare n int;begin
 if not findback_private.user_active(user_id) then raise exception 'Tài khoản đang bị khóa.' using errcode='PT403';end if;
 insert into findback_private.usage values('ai:'||user_id::text||':'||mode||':'||current_date,1,now()+interval '2 days') on conflict(key) do update set count=usage.count+1 returning count into n;
 if n>max_calls then raise exception 'Đã hết hạn mức AI hôm nay.';end if;
end $function$
;
CREATE OR REPLACE FUNCTION public.findback_store_matches(user_id uuid, results jsonb)
 RETURNS void
 LANGUAGE plpgsql
 SET search_path TO ''
AS $function$ declare x jsonb;previous text[];other text;begin
 if not findback_private.user_active(user_id) then raise exception 'Tài khoản đang bị khóa.' using errcode='PT403';end if;
 perform pg_advisory_xact_lock(hashtext('findback_pilot_commands'));
 select array_agg(id) into previous from public.fb_documents where collection='matches' and data->'participantIds' ? user_id::text;delete from public.fb_documents where collection='matches' and data->'participantIds' ? user_id::text;
 for x in select value from jsonb_array_elements(results) loop
  if not x->'participantIds' ? user_id::text then raise exception 'Invalid match participant';end if;
  if not exists(select 1 from public.fb_documents where collection='items' and id=x->>'lostId' and data->>'status' in ('ACTIVE','MATCHED')) or not exists(select 1 from public.fb_documents where collection='items' and id=x->>'foundId' and data->>'status' in ('ACTIVE','MATCHED')) then continue;end if;
  insert into public.fb_documents values('matches',x->>'id',x) on conflict(collection,id) do update set data=excluded.data;
  if not coalesce(x->>'id'=any(previous),false) then for other in select jsonb_array_elements_text(x->'participantIds') loop perform findback_private.note(other,'Có gợi ý phù hợp','Mở danh sách gợi ý để xem bài đăng tương tự.','matches');end loop;end if;
 end loop;
end $function$
;

update public.fb_documents r set data=r.data||jsonb_build_object('targetType','ITEM','targetUserId',i.data->>'ownerId','targetTitle',i.data->>'title') from public.fb_documents i where r.collection='reports' and i.collection='items' and r.data->>'targetId'=i.id and not r.data ? 'targetUserId';
update public.fb_documents r set data=r.data||jsonb_build_object('targetType','CHAT','targetUserId',(select value from jsonb_array_elements_text(c.data->'participantIds') where value<>r.data->>'authorId' limit 1),'targetTitle','Cuộc trò chuyện') from public.fb_documents c where r.collection='reports' and c.collection='chats' and r.data->>'targetId'=c.id and c.data->'participantIds' ? (r.data->>'authorId') and not r.data ? 'targetUserId';
revoke execute on all functions in schema findback_private from public,anon,authenticated;
grant execute on all functions in schema findback_private to service_role;
grant execute on function findback_private.command(text,jsonb),findback_private.snapshot(),findback_private.can_read_media(text),findback_private.cleanup_user(),findback_private.delete_check(),findback_private.access_allowed(),findback_private.require_active(),findback_private.admin(text,jsonb) to authenticated;
revoke execute on function public.findback_admin(text,jsonb),public.findback_access_check() from public,anon,authenticated;
grant execute on function public.findback_admin(text,jsonb),public.findback_access_check() to authenticated,service_role;
notify pgrst,'reload schema';
commit;
