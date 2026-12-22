-- Shared spaces. The service stores opaque, end-to-end encrypted rows and decides who may read and
-- write them. Nothing here is readable through the API except by the functions below, and each one
-- identifies its caller with auth.uid(), never with a parameter.
--
-- Errors: 42501 (HTTP 403) not allowed, PT409 (409) stale or conflicting, PT429 (429) too many tries.
begin;
create schema cents_private;
revoke all on schema cents_private from public, anon, authenticated;

create table cents_private.spaces (
    id uuid primary key,
    -- Grows by one each time the space's key is replaced.
    epoch integer not null default 1,
    -- The last row number handed out: what a phone has seen is one number.
    seq bigint not null default 0,
    -- Someone who knew the current key has gone, so an administrator's phone must replace it.
    stale boolean not null default false,
    created_at timestamptz not null default now()
);

create table cents_private.members (
    space_id uuid not null references cents_private.spaces on delete cascade,
    member_id uuid not null references auth.users on delete cascade,
    admin boolean not null default false,
    -- The member's public key, sealed with the space's key, so the service cannot swap it.
    card text check (length(card) between 40 and 2048),
    -- The space's keys, sealed for this member by whoever last replaced them.
    envelope text check (length(envelope) between 40 and 65536),
    -- The last batch of changes accepted from this member, so a retry never writes twice.
    batch uuid,
    joined_at timestamptz not null default now(),
    primary key (space_id, member_id)
);
create index members_by_user on cents_private.members (member_id);

create table cents_private.invites (
    space_id uuid primary key references cents_private.spaces on delete cascade,
    fingerprint text not null unique check (fingerprint ~ '^[A-Za-z0-9_-]{43}$'),
    envelope text not null check (length(envelope) between 40 and 65536),
    expires_at timestamptz not null default (now() + interval '1 day'),
    claimed_by uuid references auth.users on delete cascade
);

create table cents_private.records (
    space_id uuid not null references cents_private.spaces on delete cascade,
    tag text not null check (tag ~ '^[A-Za-z0-9_-]{43}$'),
    seq bigint not null,
    -- Only administrators may write a guarded row, and it stays guarded.
    guarded boolean not null default false,
    sealed text not null check (length(sealed) between 40 and 16384),
    primary key (space_id, tag)
);
create unique index records_by_seq on cents_private.records (space_id, seq);

create table cents_private.attempts (
    actor uuid not null references auth.users on delete cascade,
    at timestamptz not null default now()
);
create index attempts_by_actor on cents_private.attempts (actor, at);

alter table cents_private.spaces enable row level security;
alter table cents_private.members enable row level security;
alter table cents_private.invites enable row level security;
alter table cents_private.records enable row level security;
alter table cents_private.attempts enable row level security;
revoke all on all tables in schema cents_private from public, anon, authenticated;

-- The caller's membership, with the space locked so that two changes to it take turns.
create function cents_private.enter(room uuid, as_admin boolean) returns cents_private.members
language plpgsql set search_path = '' as $$
declare me cents_private.members;
begin
    perform 1 from cents_private.spaces where id = room for update;
    select * into me from cents_private.members where space_id = room and member_id = auth.uid();
    if not found or (as_admin and not me.admin) then raise insufficient_privilege; end if;
    return me;
end;
$$;

-- Counts a wrong code against its sender. The caller must return normally for it to be kept.
create function cents_private.refuse_guessing() returns void
language plpgsql set search_path = '' as $$
begin
    if (select count(*) from cents_private.attempts
        where actor = auth.uid() and at > now() - interval '1 hour') >= 20
    then raise sqlstate 'PT429' using message = 'too many attempts'; end if;
end;
$$;

create function public.cents_open(room uuid) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is null then raise insufficient_privilege; end if;
    if (select count(*) from cents_private.members where member_id = auth.uid()) >= 200
    then raise sqlstate 'PT429' using message = 'too many spaces'; end if;
    insert into cents_private.spaces(id) values (room) on conflict do nothing;
    if found then
        insert into cents_private.members(space_id, member_id, admin) values (room, auth.uid(), true);
    else
        perform cents_private.enter(room, true);
    end if;
    return true;
end;
$$;

-- One outstanding invitation per space: a new one replaces it, and a null proof revokes it.
create function public.cents_invite(room uuid, known_epoch integer, proof text, wrapped text) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
    perform cents_private.enter(room, true);
    delete from cents_private.invites where space_id = room;
    if proof is not null then
        if (select epoch from cents_private.spaces where id = room) <> known_epoch
        then raise sqlstate 'PT409' using message = 'stale key'; end if;
        insert into cents_private.invites(space_id, fingerprint, envelope) values (room, proof, wrapped);
    end if;
    return true;
end;
$$;

-- Null when the code is wrong, used or expired. An interrupted join can be retried by the same user.
create function public.cents_join(proof text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare ticket cents_private.invites;
begin
    if auth.uid() is null then raise insufficient_privilege; end if;
    perform cents_private.refuse_guessing();
    update cents_private.invites set claimed_by = auth.uid()
    where fingerprint = proof and expires_at > now() and (claimed_by is null or claimed_by = auth.uid())
    returning * into ticket;
    if not found then
        insert into cents_private.attempts(actor) values (auth.uid());
        return null;
    end if;
    if (select count(*) from cents_private.members where space_id = ticket.space_id) >= 50
    then raise sqlstate 'PT409' using message = 'space is full'; end if;
    insert into cents_private.members(space_id, member_id) values (ticket.space_id, auth.uid())
    on conflict do nothing;
    return jsonb_build_object('room', ticket.space_id, 'wrapped', ticket.envelope);
end;
$$;

-- Sends queued changes and returns what this phone has not seen, oldest first.
--
-- changes is {tag: [mode, sealed]}. 'set' overwrites, so the last write accepted here wins. 'new'
-- writes only when the row does not exist, for rows two phones create from the same rule. 'guard'
-- overwrites and leaves the row to administrators.
create function public.cents_exchange(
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
        if known_epoch <> space.epoch then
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

-- Removal takes effect at once. The key is replaced right after, by cents_rotate.
create function public.cents_member(room uuid, target uuid, change text) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
    perform cents_private.enter(room, true);
    if change = 'admin' then
        update cents_private.members set admin = true where space_id = room and member_id = target;
    elsif change = 'member' then
        update cents_private.members set admin = false where space_id = room and member_id = target;
    elsif change = 'remove' and target <> auth.uid() then
        delete from cents_private.members where space_id = room and member_id = target;
        delete from cents_private.invites where space_id = room;
        update cents_private.spaces set stale = true where id = room;
    else
        raise invalid_parameter_value;
    end if;
    if not exists (select 1 from cents_private.members where space_id = room and admin)
    then raise sqlstate 'PT409' using message = 'last administrator'; end if;
    return true;
end;
$$;

-- Replaces the key. envelopes is {member: sealed keys} and must cover everyone, or nobody who
-- joined meanwhile could read what comes next. Someone who never finished joining is let go.
create function public.cents_rotate(room uuid, known_epoch integer, envelopes jsonb) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
    perform cents_private.enter(room, true);
    delete from cents_private.members where space_id = room and card is null
        and joined_at < now() - interval '1 day' and member_id <> auth.uid();
    if (select epoch from cents_private.spaces where id = room) <> known_epoch
        or (select array_agg(member_id::text order by member_id::text) from cents_private.members where space_id = room)
            is distinct from (select array_agg(key order by key) from jsonb_object_keys(envelopes) key)
    then raise sqlstate 'PT409' using message = 'members changed'; end if;
    update cents_private.members set envelope = envelopes->>(member_id::text) where space_id = room;
    update cents_private.spaces set epoch = epoch + 1, stale = false where id = room;
    delete from cents_private.invites where space_id = room;
    return true;
end;
$$;

-- Leaving a space nobody else is in deletes it. The last administrator hands over the role first.
create function public.cents_depart(room uuid, destroy boolean) returns boolean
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
    delete from cents_private.invites where space_id = room and claimed_by = auth.uid();
    update cents_private.spaces set stale = true where id = room;
    return true;
end;
$$;

revoke all on function cents_private.enter(uuid,boolean), cents_private.refuse_guessing() from public, anon, authenticated;
revoke all on function public.cents_open(uuid), public.cents_invite(uuid,integer,text,text), public.cents_join(text),
    public.cents_exchange(uuid,bigint,integer,uuid,jsonb,text), public.cents_member(uuid,uuid,text),
    public.cents_rotate(uuid,integer,jsonb), public.cents_depart(uuid,boolean) from public, anon;
grant execute on function public.cents_open(uuid), public.cents_invite(uuid,integer,text,text), public.cents_join(text),
    public.cents_exchange(uuid,bigint,integer,uuid,jsonb,text), public.cents_member(uuid,uuid,text),
    public.cents_rotate(uuid,integer,jsonb), public.cents_depart(uuid,boolean) to authenticated;
commit;
