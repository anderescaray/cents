-- Run by supabase/local/run.sh, or as postgres against a disposable migrated project.
begin;
insert into auth.users(id) values ('00000000-0000-4000-8000-000000000001'),
    ('00000000-0000-4000-8000-000000000002'), ('00000000-0000-4000-8000-000000000003');

-- Every protected call must fail with the given state, or the test fails.
create function pg_temp.denied(statement text, expected text default '42501') returns void language plpgsql as $$
begin
    execute statement;
    raise exception 'allowed: %', statement;
exception when others then
    if sqlstate <> expected then raise exception '% gave % %', statement, sqlstate, sqlerrm; end if;
end;
$$;
create function pg_temp.become(who int) returns void language sql as
    $$ select set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-00000000000' || who, true); $$;
create function pg_temp.sync(room uuid, since bigint, epoch int, batch text, changes jsonb) returns jsonb language sql as
    $$ select public.cents_exchange(room, since, epoch, md5(batch)::uuid, changes, repeat('c', 60)); $$;
grant execute on all functions in schema pg_temp to authenticated;
set local role authenticated;

do $$
declare
    room constant uuid := gen_random_uuid();
    code constant text := repeat('a', 43);
    t1 constant text := repeat('1', 43);
    t2 constant text := repeat('2', 43);
    a constant text := repeat('A', 60);
    b constant text := repeat('B', 60);
    guest constant uuid := '00000000-0000-4000-8000-000000000002';
    owner constant uuid := '00000000-0000-4000-8000-000000000001';
    answer jsonb;
begin
    perform pg_temp.denied('select * from cents_private.records');
    perform pg_temp.become(1);
    perform public.cents_open(room);
    perform public.cents_open(room);
    perform public.cents_invite(room, 1, code, a);
    answer := pg_temp.sync(room, 0, 1, 'one', jsonb_build_object(t1, jsonb_build_array('set', a), t2, jsonb_build_array('guard', a)));
    assert (answer->>'seq')::int = 2 and jsonb_array_length(answer->'records') = 2, 'both rows written';

    -- A stranger gets nothing.
    perform pg_temp.become(2);
    perform pg_temp.denied(format('select pg_temp.sync(%L, 0, 1, ''x'', ''{}'')', room));
    perform pg_temp.denied(format('select public.cents_open(%L)', room));
    perform pg_temp.denied(format('select public.cents_views(%L, ''{}'')', room));
    assert public.cents_join(repeat('z', 43)) is null, 'wrong code';

    -- Joining, twice because the first answer can be lost, and only once by anybody.
    assert public.cents_join(code)->>'room' = room::text;
    assert public.cents_join(code)->>'wrapped' = a;
    perform pg_temp.become(3);
    assert public.cents_join(code) is null, 'code used by two people';

    -- A member writes ordinary rows, not guarded ones, and changes nobody's role.
    perform pg_temp.become(2);
    answer := pg_temp.sync(room, 0, 1, 'g1', jsonb_build_object(t1, jsonb_build_array('set', b)));
    assert answer->'records' @> jsonb_build_array(jsonb_build_array(t1, b, false)), 'last write wins';
    perform pg_temp.denied(format('select pg_temp.sync(%L, 0, 1, ''g2'', %L)', room, jsonb_build_object(t2, jsonb_build_array('set', b))));
    perform pg_temp.denied(format('select pg_temp.sync(%L, 0, 1, ''g3'', %L)', room, jsonb_build_object(t1, jsonb_build_array('guard', b))));
    perform pg_temp.denied(format('select public.cents_invite(%L, 1, null, null)', room));
    perform pg_temp.denied(format('select public.cents_member(%L, %L, ''admin'')', room, guest));
    perform pg_temp.denied(format('select public.cents_rotate(%L, 1, ''{}'')', room));
    perform pg_temp.denied(format('select public.cents_depart(%L, true)', room));

    -- Only what is new comes back, and a retried batch does not undo a later write.
    perform pg_temp.become(1);
    answer := pg_temp.sync(room, 2, 1, 'one', jsonb_build_object(t1, jsonb_build_array('set', a)));
    assert answer->'records' = jsonb_build_array(jsonb_build_array(t1, b, false)), 'retry is ignored';
    answer := pg_temp.sync(room, (answer->>'seq')::bigint, 1, 'two', jsonb_build_object(t1, jsonb_build_array('new', a)));
    assert answer->'records' = '[]'::jsonb, 'new never overwrites';

    -- Removing takes effect at once; replacing the key needs everybody who is left.
    perform pg_temp.denied(format('select public.cents_member(%L, %L, ''member'')', room, owner), 'PT409');
    perform public.cents_member(room, guest, 'admin');
    perform public.cents_member(room, guest, 'member');
    perform pg_temp.denied(format('select public.cents_rotate(%L, 1, %L)', room, jsonb_build_object(owner, a)), 'PT409');
    perform public.cents_member(room, guest, 'remove');
    assert (pg_temp.sync(room, 9, 1, 'r', '{}')->>'stale')::boolean, 'key must be replaced';
    answer := pg_temp.sync(room, 0, 1, 'pending', jsonb_build_object(t1, jsonb_build_array('set', a)));
    assert not (answer->>'accepted')::boolean, 'wait for rotation before writing';
    perform pg_temp.denied(format('select public.cents_invite(%L, 1, %L, %L)', room, code, a), 'PT409');
    perform public.cents_rotate(room, 1, jsonb_build_object(owner, b));
    answer := pg_temp.sync(room, 0, 2, 'pending', jsonb_build_object(t1, jsonb_build_array('set', a)));
    assert (answer->>'accepted')::boolean, 'the pending batch can be retried';
    answer := pg_temp.sync(room, 9, 1, 'three', jsonb_build_object(t1, jsonb_build_array('set', a)));
    assert not (answer->>'accepted')::boolean and answer->>'envelope' = b and (answer->>'epoch')::int = 2, 'old key refused';
    perform pg_temp.denied(format('select public.cents_invite(%L, 1, %L, %L)', room, code, a), 'PT409');
    perform pg_temp.become(2);
    perform pg_temp.denied(format('select pg_temp.sync(%L, 0, 1, ''y'', ''{}'')', room));
    assert public.cents_join(code) is null, 'removed member rejoined with the old code';

    -- The last administrator cannot leave the others behind; alone, leaving deletes.
    perform pg_temp.become(1);
    perform public.cents_invite(room, 2, repeat('d', 43), a);
    perform pg_temp.become(3);
    perform public.cents_join(repeat('d', 43));
    perform pg_temp.become(1);
    perform pg_temp.denied(format('select public.cents_depart(%L, false)', room), 'PT409');
    perform public.cents_member(room, '00000000-0000-4000-8000-000000000003', 'admin');
    perform public.cents_depart(room, false);
    perform public.cents_depart(room, false);
    perform pg_temp.become(3);
    perform public.cents_depart(room, false);
    perform pg_temp.denied(format('select pg_temp.sync(%L, 0, 2, ''z'', ''{}'')', room));

    -- Guessing codes stops working after twenty tries.
    assert public.cents_restore(repeat('z', 43)) is null;
    for i in 1..18 loop perform public.cents_join(repeat('z', 43)); end loop;
    perform pg_temp.denied('select public.cents_join(repeat(''z'', 43))', 'PT429');
end;
$$;
reset role;
do $$ begin
    assert not exists (select 1 from cents_private.spaces), 'a space was left behind';
    assert not has_function_privilege('anon', 'public.cents_exchange(uuid,bigint,integer,uuid,jsonb,text)', 'execute');
    assert not has_schema_privilege('authenticated', 'cents_private', 'usage');
end $$;
rollback;
