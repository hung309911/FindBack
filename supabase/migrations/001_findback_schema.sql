-- FindBack online pilot. Commands are serialized and transactional.
create schema if not exists findback_private;
revoke all on schema findback_private from public, anon;
grant usage on schema findback_private to authenticated, service_role;
create table public.fb_documents (
 collection text not null check(collection in ('users','items','private_details','matches','claims','chats','messages','protected_items','notifications','preferences','reviews','reports')),
 id text not null, data jsonb not null check(jsonb_typeof(data)='object'), primary key(collection,id)
);
create index fb_owner on public.fb_documents(collection,(data->>'ownerId'));
create index fb_user on public.fb_documents(collection,(data->>'userId'));
create index fb_item on public.fb_documents(collection,(data->>'itemId'));
create index fb_participants on public.fb_documents using gin ((data->'participantIds'));
create index fb_created on public.fb_documents(collection,((data->>'createdAt')::bigint) desc);
alter table public.fb_documents enable row level security;
revoke all on public.fb_documents from anon, authenticated;
grant select on public.fb_documents to authenticated;
create policy fb_read on public.fb_documents for select to authenticated using (
 (collection='items') or
 (collection in ('users','preferences') and id=(select auth.uid())::text) or
 (collection in ('private_details','protected_items') and data->>'ownerId'=(select auth.uid())::text) or
 (collection in ('matches','claims','chats','messages') and data->'participantIds' ? (select auth.uid())::text) or
 (collection='notifications' and data->>'userId'=(select auth.uid())::text) or
 (collection in ('reviews','reports') and data->>'authorId'=(select auth.uid())::text)
);
create table findback_private.usage (key text primary key, count integer not null, expires_at timestamptz not null);
alter table findback_private.usage enable row level security;
revoke all on findback_private.usage from public, anon, authenticated;
create function findback_private.getdoc(c text,k text) returns jsonb language sql stable set search_path='' as $$ select data from public.fb_documents where collection=c and id=k $$;
create function findback_private.putdoc(c text,k text,v jsonb) returns void language sql set search_path='' as $$ insert into public.fb_documents values(c,k,v) on conflict(collection,id) do update set data=excluded.data $$;
create function findback_private.note(u text,t text,b text,r text) returns void language sql set search_path='' as $$ insert into public.fb_documents values('notifications',gen_random_uuid()::text,jsonb_build_object('id',gen_random_uuid()::text,'userId',u,'title',t,'body',b,'route',r,'read',false,'createdAt',(extract(epoch from clock_timestamp())*1000)::bigint)) $$;
create function findback_private.checktext(v text,lo int,hi int) returns text language plpgsql set search_path='' as $$ begin if v is null or length(trim(v))<lo or length(v)>hi then raise exception 'Nội dung không hợp lệ (%–% ký tự).',lo,hi; end if; return trim(v); end $$;
create function findback_private.checkmedia(a jsonb,prefix text) returns jsonb language plpgsql set search_path='' as $$ declare x text; begin
 if a is null or jsonb_typeof(a)<>'array' or jsonb_array_length(a)>5 then raise exception 'Chọn tối đa 5 ảnh.';end if;
 for x in select jsonb_array_elements_text(a) loop
  if left(x,length('sb://findback-media/'||prefix))<>'sb://findback-media/'||prefix or x like '%..%' or x !~ '^sb://findback-media/[-a-zA-Z0-9_/]+\.jpg$' then raise exception 'Ảnh không thuộc tài khoản hoặc bài đăng này.';end if;
 end loop;return a;end $$;
create function findback_private.blocked(u text,v text) returns boolean language sql stable set search_path='' as $$ select coalesce(findback_private.getdoc('preferences',u)->'blocked' ? v,false) or coalesce(findback_private.getdoc('preferences',v)->'blocked' ? u,false) $$;
create function findback_private.openchat(u text,item text,other text) returns text language plpgsql set search_path='' as $$ declare k text; d jsonb; owner text; begin
 if u=other or findback_private.blocked(u,other) then raise exception 'Không thể liên hệ tài khoản này.'; end if;
 if findback_private.getdoc('users',other) is null then raise exception 'Không tìm thấy người dùng.'; end if;
 owner=coalesce(findback_private.getdoc('items',item)->>'ownerId',findback_private.getdoc('protected_items',item)->>'ownerId');
 if owner is null or owner not in (u,other) then raise exception 'Người đăng phải tham gia cuộc trò chuyện.';end if;
 k=md5(item||':'||least(u,other)||':'||greatest(u,other));d=findback_private.getdoc('chats',k);
 if d is null then perform findback_private.putdoc('chats',k,jsonb_build_object('id',k,'itemId',item,'participantIds',jsonb_build_array(u,other),'lastMessage','','updatedAt',(extract(epoch from clock_timestamp())*1000)::bigint,'unreadCounts',jsonb_build_object(u,0,other,0),'lastReadAt','{}'::jsonb));end if; return k;end $$;
create function findback_private.command(action text,args jsonb) returns jsonb language plpgsql security definer set search_path='' as $$
declare u text=auth.uid()::text; nowms bigint=(extract(epoch from clock_timestamp())*1000)::bigint; k text; itemid text; other text; body text; kind text; d jsonb; it jsonb; p jsonb; x jsonb; list jsonb; approved boolean; stars int; n int; owner text; a jsonb=coalesce(args,'{}'::jsonb); authuser auth.users%rowtype;
begin
 if u is null then raise exception 'Vui lòng đăng nhập.' using errcode='28000';end if;
 select * into authuser from auth.users where id=u::uuid;
 if authuser.id is null or authuser.banned_until>now() then raise exception 'Tài khoản không khả dụng.';end if;
 perform pg_advisory_xact_lock(hashtext('findback_pilot_commands'));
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
  if a->>'type' not in ('LOST','FOUND') or a->>'category' not in ('Electronics','Phone','Laptop','Headphones','Wallet','Bag','Keys','Documents','Student ID','Pet','Clothing','Accessories','Others') then raise exception 'Loại hoặc danh mục không hợp lệ.';end if;
  if (a->>'latitude')::numeric not between -90 and 90 or (a->>'longitude')::numeric not between -180 and 180 or (a->>'date')::bigint not between 1 and nowms+300000 then raise exception 'Vị trí hoặc ngày không hợp lệ.';end if;
  perform findback_private.checkmedia(a->'images','item_images/'||u||'/'||k||'/');
  it=(a-'privateDetails'-'date')||jsonb_build_object('id',k,'ownerId',u,'title',trim(a->>'title'),'description',trim(a->>'description'),'createdAt',nowms,'lostOrFoundDate',(a->>'date')::bigint,'status','ACTIVE','latitude',round((a->>'latitude')::numeric,3),'longitude',round((a->>'longitude')::numeric,3));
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
  k=a->>'id';itemid=a->>'itemId';it=findback_private.getdoc('items',itemid);body=findback_private.checktext(a->>'answers',10,2000);
  if it is null or it->>'type'<>'FOUND' or it->>'ownerId'=u or it->>'status' not in ('ACTIVE','MATCHED') or findback_private.blocked(u,it->>'ownerId') then raise exception 'Không thể nhận món đồ này.';end if;
  if exists(select 1 from public.fb_documents where collection='claims' and data->>'itemId'=itemid and data->>'claimantId'=u and data->>'status'<>'REJECTED') then raise exception 'Bạn đã gửi yêu cầu nhận đồ.';end if;
  perform findback_private.checkmedia(a->'proofImages','claim_evidence/'||u||'/'||k||'/');
  x=jsonb_build_object('id',k,'itemId',itemid,'claimantId',u,'finderId',it->>'ownerId','answers',body,'proofImages',a->'proofImages','verificationScore',null,'status','PENDING','createdAt',nowms,'finderConfirmed',false,'ownerConfirmed',false,'participantIds',jsonb_build_array(u,it->>'ownerId'));
  insert into public.fb_documents values('claims',k,x);perform findback_private.note(it->>'ownerId','Yêu cầu nhận đồ mới','Hãy kiểm tra bằng chứng.','verification/'||k);return jsonb_build_object('id',k);
 when 'reviewClaim' then
  k=a->>'id';x=findback_private.getdoc('claims',k);approved=(a->>'approve')::boolean;it=findback_private.getdoc('items',x->>'itemId');
  if x is null or x->>'finderId'<>u or x->>'status' not in ('PENDING','UNDER_REVIEW') or it->>'status' not in ('ACTIVE','MATCHED') or findback_private.blocked(u,x->>'claimantId') then raise exception 'Không thể duyệt yêu cầu này.';end if;
  perform findback_private.putdoc('claims',k,x||jsonb_build_object('status',case when approved then 'APPROVED' else 'REJECTED' end));
  if approved then
   perform findback_private.putdoc('items',x->>'itemId',it||'{"status":"CLAIMED"}');
   update public.fb_documents set data=data||'{"status":"REJECTED"}' where collection='claims' and id<>k and data->>'itemId'=x->>'itemId' and data->>'status' in ('PENDING','UNDER_REVIEW');
  end if;perform findback_private.note(x->>'claimantId',case when approved then 'Yêu cầu được chấp nhận' else 'Yêu cầu bị từ chối' end,'Mở yêu cầu để xem chi tiết.','verification/'||k);
 when 'openChat' then return jsonb_build_object('id',findback_private.openchat(u,a->>'itemId',a->>'otherId'));
 when 'sendMessage','readChat' then
  k=a->>'chatId';x=findback_private.getdoc('chats',k);if x is null or not x->'participantIds' ? u then raise exception 'Bạn không tham gia cuộc trò chuyện này.';end if;
  if action='readChat' then perform findback_private.putdoc('chats',k,jsonb_set(jsonb_set(x,array['unreadCounts',u],'0'),array['lastReadAt',u],to_jsonb(nowms)));return '{}';end if;
  select value into other from jsonb_array_elements_text(x->'participantIds') where value<>u limit 1;
  if findback_private.blocked(u,other) then raise exception 'Không thể gửi tin nhắn.';end if;
  body=findback_private.checktext(a->>'text',1,2000);kind=a->>'kind';if kind not in ('TEXT','IMAGE','LOCATION','ITEM','SAFE_POINT') then raise exception 'Loại tin nhắn không hợp lệ.';end if;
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
  if x is null or not x->'participantIds' ? u or x->>'status'<>'COMPLETED' or stars not between 1 and 5 then raise exception 'Hoàn tất trả đồ trước khi đánh giá.';end if;
  select value into other from jsonb_array_elements_text(x->'participantIds') where value<>u limit 1;itemid=md5(k||':'||u);
  if findback_private.getdoc('reviews',itemid) is not null then raise exception 'Bạn đã đánh giá.';end if;
  perform findback_private.putdoc('reviews',itemid,jsonb_build_object('id',itemid,'claimId',k,'authorId',u,'recipientId',other,'stars',stars,'comment',body));p=findback_private.getdoc('users',other);n=(p->>'reviewCount')::int;
  perform findback_private.putdoc('users',other,p||jsonb_build_object('rating',((p->>'rating')::numeric*n+stars)/(n+1),'reviewCount',n+1,'trustScore',least(100,(p->>'trustScore')::int+case when stars>=4 then 1 else 0 end)));
 when 'addProtected' then
  body=findback_private.checktext(a->>'title',2,100);perform findback_private.checktext(a->>'place',0,100);if (d->>'itemsProtected')::int>=100 then raise exception 'Tối đa 100 thẻ QR.';end if;
  k=gen_random_uuid()::text;itemid=gen_random_uuid()::text;perform findback_private.putdoc('protected_items',k,jsonb_build_object('id',k,'ownerId',u,'title',body,'category',a->>'category','place',a->>'place','token',itemid,'createdAt',nowms));perform findback_private.putdoc('users',u,d||jsonb_build_object('itemsProtected',(d->>'itemsProtected')::int+1));return jsonb_build_object('id',k);
 when 'removeProtected' then
  k=a->>'id';x=findback_private.getdoc('protected_items',k);if x is null or x->>'ownerId'<>u then raise exception 'Bạn không sở hữu thẻ này.';end if;
  delete from public.fb_documents where collection='protected_items' and id=k;perform findback_private.putdoc('users',u,d||jsonb_build_object('itemsProtected',greatest(0,(d->>'itemsProtected')::int-1)));
 when 'scanTag' then
  select data into x from public.fb_documents where collection='protected_items' and data->>'token'=a->>'token';if x is null then raise exception 'Không tìm thấy thẻ QR.';end if;
  k=findback_private.openchat(u,x->>'id',x->>'ownerId');perform findback_private.note(x->>'ownerId','Thẻ QR được quét','Người nhặt đã mở cuộc trò chuyện.','chat/'||k);return jsonb_build_object('id',k);
 when 'readNotifications' then update public.fb_documents set data=data||'{"read":true}' where collection='notifications' and data->>'userId'=u;
 when 'report' then
  body=findback_private.checktext(a->>'reason',3,1000);k=gen_random_uuid()::text;perform findback_private.putdoc('reports',k,jsonb_build_object('id',k,'authorId',u,'targetId',a->>'targetId','reason',body,'createdAt',nowms,'status','PENDING'));
 when 'profile' then
  body=findback_private.checktext(a->>'name',2,80);if coalesce(a->>'avatarUrl','')<>'' then perform findback_private.checkmedia(jsonb_build_array(a->>'avatarUrl'),'avatars/'||u||'/');end if;
  perform findback_private.putdoc('users',u,d||jsonb_build_object('name',body,'avatarUrl',coalesce(a->>'avatarUrl','')));
 when 'closeItem' then
  k=a->>'id';it=findback_private.getdoc('items',k);if it is null or it->>'ownerId'<>u or it->>'status' not in ('ACTIVE','MATCHED') then raise exception 'Không thể đóng bài đăng này.';end if;
  perform findback_private.putdoc('items',k,it||'{"status":"CLOSED"}');update public.fb_documents set data=data||'{"status":"REJECTED"}' where collection='claims' and data->>'itemId'=k and data->>'status' in ('PENDING','UNDER_REVIEW');
 else raise exception 'Chức năng không hợp lệ.';
 end case;return '{}';
end $$;
revoke all on all functions in schema findback_private from public,anon,authenticated;
grant execute on function findback_private.command(text,jsonb) to authenticated;
create function public.findback_command(action text,args jsonb default '{}') returns jsonb language sql security invoker set search_path='' as $$ select findback_private.command(action,args) $$;
revoke execute on function public.findback_command(text,jsonb) from public,anon;grant execute on function public.findback_command(text,jsonb) to authenticated;
create function findback_private.snapshot() returns jsonb language plpgsql security definer set search_path='' as $$ declare u text=auth.uid()::text;result jsonb;begin
 if u is null then raise exception 'Vui lòng đăng nhập.';end if;
 select jsonb_build_object('ready',true,'currentUserId',u,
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
end $$;
revoke execute on function findback_private.snapshot() from public,anon;grant execute on function findback_private.snapshot() to authenticated;
create function public.findback_snapshot() returns jsonb language sql security invoker set search_path='' as $$ select findback_private.snapshot() $$;
revoke execute on function public.findback_snapshot() from public,anon;grant execute on function public.findback_snapshot() to authenticated;
-- Private bucket. Private evidence is visible only to its claim participants.
insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types) values('findback-media','findback-media',false,6291456,array['image/jpeg']) on conflict(id) do nothing;
create function findback_private.can_read_media(path text) returns boolean language plpgsql stable security definer set search_path='' as $$ declare u text=auth.uid()::text; parts text[]=string_to_array(path,'/');begin
 if u is null then return false;end if;
 if parts[1] in ('avatars','ai_inputs','item_images','claim_evidence') and parts[2]=u then return true;end if;
 if parts[1]='avatars' then return true;end if;
 if parts[1]='item_images' then return exists(select 1 from public.fb_documents where collection='items' and data->'images' ? ('sb://findback-media/'||path));end if;
 if parts[1]='claim_evidence' then return coalesce(findback_private.getdoc('claims',parts[3])->'participantIds' ? u,false);end if;
 if parts[1]='chat_images' then return coalesce(findback_private.getdoc('chats',parts[2])->'participantIds' ? u,false);end if;
 return false;end $$;
revoke execute on function findback_private.can_read_media(text) from public,anon;grant execute on function findback_private.can_read_media(text) to authenticated;
create policy fb_media_read on storage.objects for select to authenticated using(bucket_id='findback-media' and findback_private.can_read_media(name));
create policy fb_media_insert on storage.objects for insert to authenticated with check(bucket_id='findback-media' and name !~ '\.\.' and name ~ '^[-a-zA-Z0-9_/]+\.jpg$' and (
 ((storage.foldername(name))[1] in ('item_images','claim_evidence','avatars','ai_inputs') and (storage.foldername(name))[2]=(select auth.uid())::text) or
 ((storage.foldername(name))[1]='chat_images' and (storage.foldername(name))[3]=(select auth.uid())::text and exists(select 1 from public.fb_documents where collection='chats' and id=(storage.foldername(name))[2] and data->'participantIds' ? (select auth.uid())::text))
));
create policy fb_media_delete on storage.objects for delete to authenticated using(bucket_id='findback-media' and owner_id=(select auth.uid())::text);
-- Only Edge Functions' admin client can read the encrypted Gemini credential.
create function public.findback_ai_secret() returns text language sql security invoker set search_path='' as $$ select decrypted_secret from vault.decrypted_secrets where name='findback_gemini_api_key' limit 1 $$;
revoke execute on function public.findback_ai_secret() from public,anon,authenticated;grant execute on function public.findback_ai_secret() to service_role;
create function public.findback_ai_limit(user_id uuid,mode text,max_calls int) returns void language plpgsql security invoker set search_path='' as $$ declare n int;begin
 insert into findback_private.usage values('ai:'||user_id::text||':'||mode||':'||current_date,1,now()+interval '2 days') on conflict(key) do update set count=usage.count+1 returning count into n;
 if n>max_calls then raise exception 'Đã hết hạn mức AI hôm nay.';end if;
end $$;
revoke execute on function public.findback_ai_limit(uuid,text,int) from public,anon,authenticated;grant execute on function public.findback_ai_limit(uuid,text,int) to service_role;
grant all on findback_private.usage to service_role;
create function public.findback_store_matches(user_id uuid,results jsonb) returns void language plpgsql security invoker set search_path='' as $$ declare x jsonb;begin
 perform pg_advisory_xact_lock(hashtext('findback_pilot_commands'));
 delete from public.fb_documents where collection='matches' and data->'participantIds' ? user_id::text;
 for x in select value from jsonb_array_elements(results) loop
  if not x->'participantIds' ? user_id::text then raise exception 'Invalid match participant';end if;
  if not exists(select 1 from public.fb_documents where collection='items' and id=x->>'lostId' and data->>'status' in ('ACTIVE','MATCHED')) or not exists(select 1 from public.fb_documents where collection='items' and id=x->>'foundId' and data->>'status' in ('ACTIVE','MATCHED')) then continue;end if;
  insert into public.fb_documents values('matches',x->>'id',x) on conflict(collection,id) do update set data=excluded.data;
 end loop;
end $$;
revoke execute on function public.findback_store_matches(uuid,jsonb) from public,anon,authenticated;grant execute on function public.findback_store_matches(uuid,jsonb) to service_role;
grant all on public.fb_documents to service_role;

