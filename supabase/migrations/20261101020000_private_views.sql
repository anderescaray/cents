-- A recipient creates a one-time request and shows its secret to the publisher out of band.
-- Only this pair can fetch the sealed report. Neither party can grant access to a third reader.
begin;
create table cents_private.family_views (
    space_id uuid not null,
    reader uuid not null,
    writer uuid,
    ticket text primary key check (ticket ~ '^[A-Za-z0-9_-]{43}$'),
    requested timestamptz not null default now(),
    payload text check (length(payload) between 40 and 8388608),
    check (writer <> reader),
    check ((writer is null) = (payload is null)),
    unique (space_id, writer, reader),
    foreign key (space_id, reader) references cents_private.members on delete cascade,
    foreign key (space_id, writer) references cents_private.members on delete cascade
);
alter table cents_private.family_views enable row level security;
revoke all on cents_private.family_views from public, anon, authenticated;

create function public.cents_family(room uuid, operation text, proof text, sealed text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare actor uuid := auth.uid();
begin
    -- An empty result also invalidates a local cache after the household is deleted.
    if operation = 'list' then
        return coalesce((select jsonb_object_agg(ticket, jsonb_build_object(
            'outgoing', coalesce(writer = actor, false),
            'active', writer is not null,
            'payload', case when reader = actor then payload end
        )) from cents_private.family_views
        where space_id = room and actor in (reader, writer)
          and (writer is not null or requested > now() - interval '10 minutes')), '{}'::jsonb);
    end if;
    perform 1 from cents_private.members where space_id = room and member_id = actor for key share;
    if not found then raise insufficient_privilege; end if;
    case operation
        when 'request' then
            delete from cents_private.family_views where space_id = room and reader = actor and writer is null;
            insert into cents_private.family_views(space_id, reader, ticket) values (room, actor, proof);
        when 'grant' then
            update cents_private.family_views set writer = actor, payload = sealed
                where space_id = room and ticket = proof and reader <> actor and writer is null
                  and requested > now() - interval '10 minutes';
            if not found then raise insufficient_privilege; end if;
        when 'publish' then
            update cents_private.family_views set payload = sealed
                where space_id = room and ticket = proof and writer = actor;
            if not found then raise insufficient_privilege; end if;
        when 'remove' then
            delete from cents_private.family_views where space_id = room and ticket = proof
                and actor in (writer, reader);
        else raise invalid_parameter_value;
    end case;
    return 'true'::jsonb;
end;
$$;
revoke all on function public.cents_family(uuid,text,text,text) from public, anon;
grant execute on function public.cents_family(uuid,text,text,text) to authenticated;
commit;
