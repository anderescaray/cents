-- One member's own finances, sealed for one other member of the same space. Being in the space
-- grants nothing here: each row exists because its writer chose its reader. Leaving the space, or
-- being removed from it, deletes the rows on both sides.
begin;
create sequence cents_private.view_versions;
create table cents_private.views (
    space_id uuid not null,
    writer uuid not null,
    reader uuid not null,
    version bigint not null default nextval('cents_private.view_versions'),
    payload text not null check (length(payload) between 40 and 2097152),
    primary key (space_id, writer, reader),
    check (writer <> reader),
    foreign key (space_id, writer) references cents_private.members on delete cascade,
    foreign key (space_id, reader) references cents_private.members on delete cascade
);
create index views_by_reader on cents_private.views (space_id, reader);
alter table cents_private.views enable row level security;
revoke all on cents_private.views from public, anon, authenticated;
revoke all on sequence cents_private.view_versions from public, anon, authenticated;

-- is_new is false when refreshing, so an old phone cannot bring back a grant already withdrawn.
create function public.cents_view_put(room uuid, target uuid, sealed text, is_new boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
    perform cents_private.enter(room, false);
    if not exists (select 1 from cents_private.members where space_id = room and member_id = target)
    then raise insufficient_privilege; end if;
    update cents_private.views set payload = sealed, version = nextval('cents_private.view_versions')
    where space_id = room and writer = auth.uid() and reader = target;
    if not found and is_new then
        insert into cents_private.views(space_id, writer, reader, payload) values (room, auth.uid(), target, sealed);
        return true;
    end if;
    return found;
end;
$$;

-- Ends one direction. Either side may: the writer stops sharing, the reader stops looking.
create function public.cents_view_drop(room uuid, from_member uuid, to_member uuid) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
    perform cents_private.enter(room, false);
    if auth.uid() not in (from_member, to_member) then raise insufficient_privilege; end if;
    delete from cents_private.views where space_id = room and writer = from_member and reader = to_member;
    return true;
end;
$$;

-- known is {writer: version}: a snapshot this phone already has is named but not sent again.
create function public.cents_views(room uuid, known jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
begin
    perform cents_private.enter(room, false);
    return jsonb_build_object(
        'readers', (select coalesce(jsonb_agg(reader), '[]'::jsonb) from cents_private.views
            where space_id = room and writer = auth.uid()),
        'writers', (select coalesce(jsonb_object_agg(writer, jsonb_build_object('version', version,
            'payload', case when known->>(writer::text) is distinct from version::text then payload end)), '{}'::jsonb)
            from cents_private.views where space_id = room and reader = auth.uid()));
end;
$$;

revoke all on function public.cents_view_put(uuid,uuid,text,boolean), public.cents_view_drop(uuid,uuid,uuid),
    public.cents_views(uuid,jsonb) from public, anon;
grant execute on function public.cents_view_put(uuid,uuid,text,boolean), public.cents_view_drop(uuid,uuid,uuid),
    public.cents_views(uuid,jsonb) to authenticated;
commit;
