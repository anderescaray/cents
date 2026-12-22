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
    fresh constant text := '00000000-0000-4000-8000-000000000002';
    other constant text := '00000000-0000-4000-8000-000000000003';
begin
    perform set_config('request.jwt.claim.sub',owner,true);
    perform public.cents_invite(room, code, body);
    perform public.cents_backup(code, array[room], body);
    perform set_config('request.jwt.claim.sub',fresh,true);
    assert public.cents_restore(code)->>'wrapped' = body;
    assert public.cents_restore(code)->>'wrapped' = body;
    assert public.cents_exchange(room,'{}')->>'owner' = fresh;
    perform set_config('request.jwt.claim.sub',owner,true);
    begin
        perform public.cents_exchange(room,'{}');
        raise exception 'old device still authorized';
    exception when insufficient_privilege then null; end;
    perform set_config('request.jwt.claim.sub',other,true);
    begin
        perform public.cents_restore(code);
        raise exception 'reused transfer';
    exception when insufficient_privilege then null; end;
end;
$$;
rollback;
