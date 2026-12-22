-- Keep pending writes on the device until the next key is ready.
begin;

create or replace function cents_private.refuse_guessing() returns void
language plpgsql set search_path = '' as $$
begin
    -- Join and recovery share a single per-user window, including concurrent requests.
    perform pg_advisory_xact_lock(hashtextextended(auth.uid()::text, 0));
    delete from cents_private.attempts where actor = auth.uid() and at <= now() - interval '1 hour';
    if (select count(*) from cents_private.attempts
        where actor = auth.uid() and at > now() - interval '1 hour') >= 20
    then raise sqlstate 'PT429' using message = 'too many attempts'; end if;
end;
$$;

create or replace function public.cents_invite(room uuid, known_epoch integer, proof text, wrapped text) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
    perform cents_private.enter(room, true);
    delete from cents_private.invites where space_id = room;
    if proof is not null then
        if exists (select 1 from cents_private.spaces where id = room and (stale or epoch is distinct from known_epoch))
        then raise sqlstate 'PT409' using message = 'stale key'; end if;
        insert into cents_private.invites(space_id, fingerprint, envelope) values (room, proof, wrapped);
    end if;
    return true;
end;
$$;

create or replace function public.cents_join(proof text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare ticket cents_private.invites;
    locked_room uuid;
begin
    if auth.uid() is null then raise insufficient_privilege; end if;
    perform cents_private.refuse_guessing();
    -- Lock in the same order as removal and rotation, then recheck the ticket.
    select s.id into locked_room from cents_private.spaces s join cents_private.invites i on i.space_id = s.id
        where i.fingerprint = proof and not s.stale for update of s;
    if not found then
        insert into cents_private.attempts(actor) values (auth.uid());
        return null;
    end if;
    update cents_private.invites set claimed_by = auth.uid()
    where space_id = locked_room and fingerprint = proof and expires_at > now() and (claimed_by is null or claimed_by = auth.uid())
    returning * into ticket;
    if not found then
        insert into cents_private.attempts(actor) values (auth.uid());
        return null;
    end if;
    if not exists (select 1 from cents_private.members where space_id = ticket.space_id and member_id = auth.uid())
        and (select count(*) from cents_private.members where space_id = ticket.space_id) >= 50
    then raise sqlstate 'PT409' using message = 'space is full'; end if;
    insert into cents_private.members(space_id, member_id) values (ticket.space_id, auth.uid())
    on conflict do nothing;
    return jsonb_build_object('room', ticket.space_id, 'wrapped', ticket.envelope);
end;
$$;

create or replace function public.cents_exchange(
    room uuid, since bigint, known_epoch integer, batch_id uuid, changes jsonb, my_card text
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    me cents_private.members;
    space cents_private.spaces;
    accepted boolean := true;
    added integer;
    last bigint;
    page jsonb;
begin
    me := cents_private.enter(room, false);
    if my_card is not null then
        update cents_private.members set card = my_card where space_id = room and member_id = me.member_id;
    end if;
    select * into space from cents_private.spaces where id = room;
    if changes <> '{}'::jsonb and me.batch is distinct from batch_id then
        if (select count(*) from jsonb_object_keys(changes)) > 500 then raise data_exception; end if;
        if space.stale or known_epoch is distinct from space.epoch then
            accepted := false;
        else
            if not me.admin and exists (
                select 1 from jsonb_each(changes) c
                left join cents_private.records r on r.space_id = room and r.tag = c.key
                where c.value->>0 = 'guard' or r.guarded
            ) then raise insufficient_privilege; end if;
            insert into cents_private.records as r (space_id, tag, seq, guarded, sealed)
            select room, key, space.seq + row_number() over (order by key), value->>0 = 'guard', value->>1
            from jsonb_each(changes)
            where value->>0 in ('set', 'guard') or not exists (
                select 1 from cents_private.records old where old.space_id = room and old.tag = key)
            on conflict (space_id, tag) do update
                set sealed = excluded.sealed, seq = excluded.seq, guarded = r.guarded or excluded.guarded;
            get diagnostics added = row_count;
            if (select count(*) from cents_private.records where space_id = room) > 50000
            then raise sqlstate 'PT429' using message = 'space is full'; end if;
            update cents_private.spaces set seq = seq + added where id = room returning * into space;
            update cents_private.members set batch = batch_id where space_id = room and member_id = me.member_id;
        end if;
    end if;
    select coalesce(jsonb_agg(jsonb_build_array(p.tag, p.sealed, p.guarded) order by p.seq), '[]'::jsonb), max(p.seq)
    into page, last
    from (select * from cents_private.records where space_id = room and seq > since order by seq limit 500) p;
    return jsonb_build_object(
        'accepted', accepted, 'epoch', space.epoch, 'stale', space.stale,
        'seq', coalesce(last, greatest(since, space.seq)), 'more', coalesce(last < space.seq, false),
        'envelope', case when known_epoch <> space.epoch then me.envelope end,
        'members', (select jsonb_agg(jsonb_build_object('id', member_id, 'admin', admin, 'card', card)
            order by joined_at, member_id) from cents_private.members where space_id = room),
        'self', me.member_id, 'records', page);
end;
$$;

create or replace function public.cents_rotate(room uuid, known_epoch integer, envelopes jsonb) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
    perform cents_private.enter(room, true);
    delete from cents_private.members where space_id = room and card is null
        and joined_at < now() - interval '1 day' and member_id <> auth.uid();
    if (select epoch from cents_private.spaces where id = room) is distinct from known_epoch
        or exists (select 1 from jsonb_each_text(envelopes) where value is null)
        or (select array_agg(member_id::text order by member_id::text) from cents_private.members where space_id = room)
            is distinct from (select array_agg(key order by key) from jsonb_object_keys(envelopes) key)
    then raise sqlstate 'PT409' using message = 'members changed'; end if;
    update cents_private.members set envelope = envelopes->>(member_id::text) where space_id = room;
    update cents_private.spaces set epoch = epoch + 1, stale = false where id = room;
    delete from cents_private.invites where space_id = room;
    return true;
end;
$$;

create or replace function public.cents_depart(room uuid, destroy boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
    if not exists (select 1 from cents_private.members where space_id = room and member_id = auth.uid())
    then return true; end if;
    perform cents_private.enter(room, destroy);
    if destroy or (select count(*) from cents_private.members where space_id = room) = 1 then
        delete from cents_private.spaces where id = room;
        return true;
    end if;
    delete from cents_private.members where space_id = room and member_id = auth.uid();
    if not exists (select 1 from cents_private.members where space_id = room and admin)
    then raise sqlstate 'PT409' using message = 'last administrator'; end if;
    delete from cents_private.invites where space_id = room;
    update cents_private.spaces set stale = true where id = room;
    return true;
end;
$$;

commit;
