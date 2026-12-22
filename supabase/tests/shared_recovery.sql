begin;
insert into auth.users(id) values ('00000000-0000-4000-8000-000000000001'),
    ('00000000-0000-4000-8000-000000000002'), ('00000000-0000-4000-8000-000000000003');
set local role authenticated;
do $$
declare
    room constant uuid := gen_random_uuid();
    other_room constant uuid := gen_random_uuid();
    code constant text := repeat('a', 43);
    body constant text := repeat('b', 80);
    old constant text := '00000000-0000-4000-8000-000000000001';
    fresh constant text := '00000000-0000-4000-8000-000000000002';
    other constant text := '00000000-0000-4000-8000-000000000003';
    answer jsonb;
begin
    perform set_config('request.jwt.claim.sub', other, true);
    perform public.cents_open(other_room);
    perform set_config('request.jwt.claim.sub', old, true);
    perform public.cents_open(room);
    begin
        perform public.cents_backup(code, array[room, other_room], body);
        raise exception 'backed up a space of someone else';
    exception when insufficient_privilege then null; end;
    perform public.cents_backup(code, array[room], body);
    assert public.cents_restore(code) is null, 'restored onto itself';

    perform set_config('request.jwt.claim.sub', fresh, true);
    assert public.cents_restore(code)->>'wrapped' = body;
    assert public.cents_restore(code)->>'wrapped' = body, 'a lost answer can be asked for again';
    answer := public.cents_exchange(room, 0, 1, gen_random_uuid(), '{}', body);
    assert answer->'members'->0->>'admin' = 'true' and (answer->>'stale')::boolean, 'role moved, key to be replaced';

    perform set_config('request.jwt.claim.sub', old, true);
    begin
        perform public.cents_exchange(room, 0, 1, gen_random_uuid(), '{}', null);
        raise exception 'old phone still authorized';
    exception when insufficient_privilege then null; end;
    perform set_config('request.jwt.claim.sub', other, true);
    assert public.cents_restore(code) is null, 'code used twice';
end;
$$;
rollback;
