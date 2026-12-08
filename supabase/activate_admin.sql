begin;
do $$ declare chosen uuid;begin
 select id into strict chosen from auth.users where lower(email)='hung90879087@gmail.com';
 insert into findback_private.admin_members(user_id,active) values(chosen,true) on conflict(user_id) do update set active=true;
end $$;
commit;
