-- One recovery code per phone. Using it moves the memberships to the new phone and ends the old
-- one's, so a code is worth access to the spaces: it is sealed, single use and rate limited.
begin;
create table cents_private.transfers (
    source_id uuid primary key references auth.users on delete cascade,
    claimed_by uuid references auth.users on delete cascade,
    fingerprint text not null unique check (fingerprint ~ '^[A-Za-z0-9_-]{43}$'),
    rooms uuid[] not null check (cardinality(rooms) between 1 and 200),
    envelope text not null check (length(envelope) between 40 and 1048576)
);
alter table cents_private.transfers enable row level security;
revoke all on cents_private.transfers from public, anon, authenticated;

-- A null proof withdraws the code.
create function public.cents_backup(proof text, rooms uuid[], wrapped text) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is null then raise insufficient_privilege; end if;
    if proof is null then
        delete from cents_private.transfers where source_id = auth.uid();
        return true;
    end if;
    if (select count(*) from cents_private.members m
        where m.space_id = any(rooms) and m.member_id = auth.uid()) <> cardinality(rooms)
    then raise insufficient_privilege; end if;
    insert into cents_private.transfers(source_id, fingerprint, rooms, envelope)
    values (auth.uid(), proof, rooms, wrapped)
    on conflict (source_id) do update set fingerprint = excluded.fingerprint,
        rooms = excluded.rooms, envelope = excluded.envelope, claimed_by = null;
    return true;
end;
$$;

-- Null when the code is wrong or used. The phone that used it can ask again after a lost response.
create function public.cents_restore(proof text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    snapshot cents_private.transfers;
    active uuid[];
begin
    if auth.uid() is null then raise insufficient_privilege; end if;
    perform cents_private.refuse_guessing();
    select * into snapshot from cents_private.transfers
    where fingerprint = proof and source_id <> auth.uid()
      and (claimed_by is null or claimed_by = auth.uid()) for update;
    if not found then
        insert into cents_private.attempts(actor) values (auth.uid());
        return null;
    end if;
    if snapshot.claimed_by is null then
        perform 1 from cents_private.spaces where id = any(snapshot.rooms) order by id for update;
        select array_agg(space_id) into active from cents_private.members
        where member_id = snapshot.source_id and space_id = any(snapshot.rooms);
        if active is null then return null; end if;
        delete from cents_private.invites where space_id = any(active);
        insert into cents_private.members as m (space_id, member_id, admin, envelope)
        select space_id, auth.uid(), admin, envelope from cents_private.members
        where member_id = snapshot.source_id and space_id = any(active)
        on conflict (space_id, member_id) do update set admin = m.admin or excluded.admin, envelope = excluded.envelope;
        delete from cents_private.members where space_id = any(active) and member_id = snapshot.source_id;
        update cents_private.spaces set stale = true where id = any(active);
        update cents_private.transfers set claimed_by = auth.uid(), rooms = active where fingerprint = proof;
    else
        active := snapshot.rooms;
    end if;
    return jsonb_build_object('wrapped', snapshot.envelope, 'rooms', active);
end;
$$;

revoke all on function public.cents_backup(text,uuid[],text), public.cents_restore(text) from public, anon;
grant execute on function public.cents_backup(text,uuid[],text), public.cents_restore(text) to authenticated;
commit;
