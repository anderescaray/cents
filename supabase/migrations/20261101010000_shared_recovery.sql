-- A snapshot is transferable once. A successful transfer removes previous access to these
-- memberships. Never copy a refresh token or grant server access based on a display name.
begin;
create table cents_private.transfers (
    source_id uuid primary key references auth.users on delete cascade,
    claimed_by uuid references auth.users on delete cascade,
    fingerprint text not null unique check (fingerprint ~ '^[A-Za-z0-9_-]{43}$'),
    rooms uuid[] not null check (cardinality(rooms) between 1 and 512),
    envelope text not null check (length(envelope) between 32 and 120000)
);
alter table cents_private.transfers enable row level security;
revoke all on cents_private.transfers from public, anon, authenticated;

create function public.cents_backup(proof text, rooms uuid[], wrapped text) returns uuid
language plpgsql security definer set search_path = '' as $$
begin
    if (select count(*) from cents_private.members
        where space_id = any(rooms) and member_id = auth.uid()) <> cardinality(rooms)
    then raise insufficient_privilege; end if;
    delete from cents_private.transfers where claimed_by = auth.uid();
    insert into cents_private.transfers(source_id, fingerprint, rooms, envelope)
    values (auth.uid(), proof, rooms, wrapped)
    on conflict (source_id) do update set fingerprint = excluded.fingerprint,
        rooms = excluded.rooms, envelope = excluded.envelope, claimed_by = null;
    return auth.uid();
end;
$$;

create function public.cents_restore(proof text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    snapshot cents_private.transfers;
    active uuid[];
begin
    select * into snapshot from cents_private.transfers
    where fingerprint = proof and (claimed_by is null or claimed_by = auth.uid()) for update;
    if not found or snapshot.source_id = auth.uid() then raise insufficient_privilege; end if;
    if snapshot.claimed_by is null then
        perform 1 from cents_private.spaces where id = any(snapshot.rooms) order by id for update;
        select array_agg(space_id) into active from cents_private.members
            where member_id = snapshot.source_id and space_id = any(snapshot.rooms);
        if active is null then raise insufficient_privilege; end if;
        delete from cents_private.invites i using cents_private.spaces s
            where s.id = i.space_id and i.space_id = any(active)
            and (i.claimed_by = snapshot.source_id or s.owner_id = snapshot.source_id);
        update cents_private.spaces set owner_id = auth.uid()
            where id = any(active) and owner_id = snapshot.source_id;
        insert into cents_private.members select unnest(active), auth.uid() on conflict do nothing;
        delete from cents_private.members where space_id = any(active) and member_id = snapshot.source_id;
        update cents_private.transfers set claimed_by = auth.uid(), rooms = active where fingerprint = proof;
    else
        active := snapshot.rooms;
    end if;
    return jsonb_build_object('wrapped',snapshot.envelope,'rooms',active);
end;
$$;

revoke all on function public.cents_backup(text,uuid[],text), public.cents_restore(text) from public, anon;
grant execute on function public.cents_backup(text,uuid[],text), public.cents_restore(text) to authenticated;
commit;
