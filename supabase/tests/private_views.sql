begin;
insert into auth.users(id) values ('00000000-0000-4000-8000-000000000001'),
    ('00000000-0000-4000-8000-000000000002'), ('00000000-0000-4000-8000-000000000003');
set local role authenticated;
do $$
declare
    room constant uuid := gen_random_uuid();
    body constant text := repeat('b', 80);
    writer constant uuid := '00000000-0000-4000-8000-000000000001';
    reader constant uuid := '00000000-0000-4000-8000-000000000002';
    third constant uuid := '00000000-0000-4000-8000-000000000003';
    answer jsonb;
    version text;
begin
    perform set_config('request.jwt.claim.sub', writer::text, true);
    perform public.cents_open(room);
    for i in 2..3 loop
        perform set_config('request.jwt.claim.sub', writer::text, true);
        perform public.cents_invite(room, 1, repeat(i::text, 43), body);
        perform set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-00000000000' || i, true);
        perform public.cents_join(repeat(i::text, 43));
    end loop;

    -- Being in the household shows nothing by itself.
    perform set_config('request.jwt.claim.sub', reader::text, true);
    assert public.cents_views(room, '{}') = '{"readers": [], "writers": {}}'::jsonb;

    perform set_config('request.jwt.claim.sub', writer::text, true);
    assert not public.cents_view_put(room, reader, body, false), 'a refresh must not create a grant';
    assert public.cents_view_put(room, reader, body, true);
    assert public.cents_views(room, '{}')->'readers' = jsonb_build_array(reader);
    begin
        perform public.cents_view_put(room, gen_random_uuid(), body, true);
        raise exception 'granted to someone outside';
    exception when insufficient_privilege then null; end;

    -- The chosen reader sees it, not in return and not for anyone else, and cannot write it.
    perform set_config('request.jwt.claim.sub', reader::text, true);
    answer := public.cents_views(room, '{}')->'writers'->(writer::text);
    assert answer->>'payload' = body;
    version := answer->>'version';
    assert public.cents_views(room, jsonb_build_object(writer, version))->'writers'->(writer::text)->'payload' = 'null'::jsonb;
    assert not public.cents_view_put(room, writer, body, false), 'grants go one way';
    perform set_config('request.jwt.claim.sub', third::text, true);
    assert public.cents_views(room, '{}') = '{"readers": [], "writers": {}}'::jsonb, 'a third member sees nothing';
    begin
        perform public.cents_view_drop(room, writer, reader);
        raise exception 'dropped by a third member';
    exception when insufficient_privilege then null; end;

    -- Withdrawn, and a phone that missed it cannot bring it back.
    perform set_config('request.jwt.claim.sub', writer::text, true);
    perform public.cents_view_drop(room, writer, reader);
    assert not public.cents_view_put(room, reader, body, false);
    perform set_config('request.jwt.claim.sub', reader::text, true);
    assert public.cents_views(room, '{}')->'writers' = '{}'::jsonb;

    -- Removal from the space ends it on both sides.
    perform set_config('request.jwt.claim.sub', writer::text, true);
    perform public.cents_view_put(room, reader, body, true);
    perform public.cents_member(room, reader, 'remove');
    assert public.cents_views(room, '{}')->'readers' = '[]'::jsonb;
    perform set_config('request.jwt.claim.sub', reader::text, true);
    begin
        perform public.cents_views(room, '{}');
        raise exception 'removed member still reads';
    exception when insufficient_privilege then null; end;
end;
$$;
rollback;
