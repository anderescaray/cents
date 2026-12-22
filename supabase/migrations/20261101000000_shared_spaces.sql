-- Run once in a new Supabase project. All RPCs use auth.uid() supplied by PostgREST.
begin;
create schema cents_private;
revoke all on schema cents_private from public, anon, authenticated;

create table cents_private.spaces (
    id uuid primary key,
    owner_id uuid not null references auth.users(id) on delete restrict
);
create table cents_private.members (
    space_id uuid references cents_private.spaces on delete cascade,
    member_id uuid references auth.users on delete cascade,
    primary key (space_id, member_id)
);
create table cents_private.invites (
    space_id uuid primary key references cents_private.spaces on delete cascade,
    fingerprint text not null unique check (fingerprint ~ '^[A-Za-z0-9_-]{43}$'),
    envelope text not null check (length(envelope) between 32 and 512),
    expires_at timestamptz not null default (now() + interval '1 day'),
    claimed_by uuid references auth.users on delete cascade
);
create table cents_private.records (
    space_id uuid references cents_private.spaces on delete cascade,
    tag text check (tag ~ '^[A-Za-z0-9_-]{43}$'),
    sealed text not null check (length(sealed) between 40 and 200000),
    primary key (space_id, tag)
);
alter table cents_private.spaces enable row level security;
alter table cents_private.members enable row level security;
alter table cents_private.invites enable row level security;
alter table cents_private.records enable row level security;
revoke all on all tables in schema cents_private from public, anon, authenticated;

-- One outstanding invite per space. A new one invalidates the previous code.
create function public.cents_invite(room uuid, proof text, wrapped text) returns uuid
language plpgsql security definer set search_path = '' as $$
begin
    insert into cents_private.spaces values (room, auth.uid()) on conflict do nothing;
    perform 1 from cents_private.spaces where id = room and owner_id = auth.uid() for update;
    if not found then raise insufficient_privilege; end if;
    insert into cents_private.members values (room, auth.uid()) on conflict do nothing;
    delete from cents_private.invites where space_id = room;
    if proof is not null then
        insert into cents_private.invites(space_id, fingerprint, envelope) values (room, proof, wrapped);
    end if;
    return room;
end;
$$;

-- An interrupted join can be retried only by the same anonymous user.
create function public.cents_join(proof text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare ticket cents_private.invites;
begin
    update cents_private.invites set claimed_by = auth.uid()
    where fingerprint = proof and expires_at > now() and (claimed_by is null or claimed_by = auth.uid())
    returning * into ticket;
    if not found then raise insufficient_privilege; end if;
    insert into cents_private.members values (ticket.space_id, auth.uid()) on conflict do nothing;
    return jsonb_build_object('room',ticket.space_id,'wrapped',ticket.envelope);
end;
$$;

create function public.cents_exchange(room uuid, changes jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare creator uuid;
begin
    select s.owner_id into creator from cents_private.spaces s
    join cents_private.members m on s.id = m.space_id
    where s.id = room and m.member_id = auth.uid() for update;
    if not found then raise insufficient_privilege; end if;
    if octet_length(changes::text) > 8388608 then raise data_exception; end if;
    insert into cents_private.records as r (space_id, tag, sealed)
    select room, key, value from jsonb_each_text(changes)
    on conflict (space_id, tag) do update set sealed = excluded.sealed;
    return jsonb_build_object('owner',creator,'records',coalesce(
        (select jsonb_object_agg(tag, sealed) from cents_private.records where space_id = room),
        '{}'::jsonb));
end;
$$;

create function public.cents_depart(room uuid, destroy boolean) returns uuid
language plpgsql security definer set search_path = '' as $$
declare creator uuid;
begin
    select owner_id into creator from cents_private.spaces where id = room for update;
    if not found then return room; end if;
    if destroy and creator = auth.uid() then
        delete from cents_private.spaces where id = room;
    elsif not destroy and creator <> auth.uid() then
        delete from cents_private.invites where space_id = room and claimed_by = auth.uid();
        delete from cents_private.members where space_id = room and member_id = auth.uid();
    else
        raise insufficient_privilege;
    end if;
    return room;
end;
$$;

revoke all on function public.cents_invite(uuid,text,text), public.cents_join(text),
    public.cents_exchange(uuid,jsonb), public.cents_depart(uuid,boolean) from public, anon;
grant execute on function public.cents_invite(uuid,text,text), public.cents_join(text),
    public.cents_exchange(uuid,jsonb), public.cents_depart(uuid,boolean) to authenticated;
commit;
