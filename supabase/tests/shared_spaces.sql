-- Run as postgres against a disposable migrated Supabase test project.
begin;
insert into auth.users(id) values ('00000000-0000-4000-8000-000000000001'),
    ('00000000-0000-4000-8000-000000000002'), ('00000000-0000-4000-8000-000000000003');
set local role authenticated;
do $$
declare
    room constant uuid := gen_random_uuid();
    code constant text := repeat('a',43);
    body constant text := repeat('b',80);
    owner constant text := '00000000-0000-4000-8000-000000000001';
    guest constant text := '00000000-0000-4000-8000-000000000002';
    other constant text := '00000000-0000-4000-8000-000000000003';
begin
    perform set_config('request.jwt.claim.sub',owner,true);
    perform public.cents_invite(room, code, body);
    perform public.cents_exchange(room, jsonb_build_object(code,body));
    perform set_config('request.jwt.claim.sub',guest,true);
    begin
        perform public.cents_exchange(room,'{}');
        raise exception 'nonmember reads';
    exception when insufficient_privilege then null; end;
    perform public.cents_join(code);
    perform public.cents_join(code);
    assert public.cents_exchange(room,'{}')->'records'->>code = body;
    begin
        perform public.cents_invite(room, code, body);
        raise exception 'nonowner invites';
    exception when insufficient_privilege then null; end;
    begin
        perform public.cents_depart(room,true);
        raise exception 'nonowner deletes';
    exception when insufficient_privilege then null; end;
    perform set_config('request.jwt.claim.sub',other,true);
    begin
        perform public.cents_join(code);
        raise exception 'reused invite';
    exception when insufficient_privilege then null; end;
    perform set_config('request.jwt.claim.sub',guest,true);
    perform public.cents_depart(room,false);
    begin
        perform public.cents_exchange(room,'{}');
        raise exception 'departed reads';
    exception when insufficient_privilege then null; end;
    perform set_config('request.jwt.claim.sub',owner,true);
    perform public.cents_depart(room,true);
end;
$$;
rollback;
