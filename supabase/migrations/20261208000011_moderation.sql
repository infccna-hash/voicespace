-- Moderation queue for community moderators, and automatic hiding of heavily reported content.
begin;

-- Content reported by 3+ different people is hidden until a moderator reviews it.
create or replace function public.auto_hide_reported()
returns trigger language plpgsql security definer set search_path = '' as $$
declare n int;
begin
  if new.target_type not in ('post', 'comment') then return new; end if;
  select count(distinct reporter_id) into n from public.reports
   where target_type = new.target_type and target_id = new.target_id and status in ('open', 'reviewing');
  if n >= 3 then
    if new.target_type = 'post' then
      update public.posts set moderation_status = 'hidden' where id = new.target_id and moderation_status = 'ok';
    else
      update public.comments set moderation_status = 'hidden' where id = new.target_id and moderation_status = 'ok';
    end if;
  end if;
  return new;
end $$;

drop trigger if exists on_report_filed on public.reports;
create trigger on_report_filed after insert on public.reports
  for each row execute function public.auto_hide_reported();

-- Open reports about posts and comments in a community, grouped per item. Moderators only.
create or replace function public.community_reports(cid uuid)
returns table (
  target_type text, target_id uuid, post_id uuid, author_id uuid, author_handle text,
  audio_path text, duration_ms int, title text, moderation_status text,
  reasons text[], details text[], reports int, first_reported timestamptz
)
language plpgsql stable security definer set search_path = '' as $$
begin
  if not public.is_community_mod(cid) then
    raise exception 'not a moderator' using errcode = '42501';
  end if;
  return query
    with open_reports as (
      select r.target_type, r.target_id, r.reason, r.details, r.created_at, r.reporter_id
        from public.reports r where r.status in ('open', 'reviewing') and r.target_type in ('post', 'comment')
    ), items as (
      select 'post'::text as t, p.id, p.id as pid, p.author_id, p.audio_path, p.duration_ms, p.title, p.moderation_status
        from public.posts p where p.community_id = cid
      union all
      select 'comment', c.id, c.post_id, c.author_id, c.audio_path, c.duration_ms, null, c.moderation_status
        from public.comments c join public.posts p on p.id = c.post_id where p.community_id = cid
    )
    select i.t, i.id, i.pid, i.author_id, pr.handle::text, i.audio_path, i.duration_ms::int, i.title::text, i.moderation_status::text,
           array_agg(distinct o.reason::text), array_remove(array_agg(o.details::text), null),
           count(distinct o.reporter_id)::int, min(o.created_at)
      from items i
      join open_reports o on o.target_type = i.t and o.target_id = i.id
      left join public.profiles pr on pr.id = i.author_id
     group by i.t, i.id, i.pid, i.author_id, pr.handle, i.audio_path, i.duration_ms, i.title, i.moderation_status
     order by count(distinct o.reporter_id) desc, min(o.created_at);
end $$;

-- A moderator's decision: 'remove' takes the content down, 'keep' restores it; both close its reports.
create or replace function public.resolve_reports(target_kind text, target uuid, decision text)
returns void language plpgsql security definer set search_path = '' as $$
begin
  if decision not in ('remove', 'keep') then
    raise exception 'invalid decision' using errcode = '22023';
  end if;
  -- moderate_content checks that the caller moderates the item's community.
  perform public.moderate_content(target_kind, target, case when decision = 'remove' then 'removed' else 'ok' end);
  update public.reports
     set status = case when decision = 'remove' then 'actioned' else 'dismissed' end
   where target_type = target_kind and target_id = target and status in ('open', 'reviewing');
end $$;

revoke execute on function public.community_reports(uuid) from public, anon;
revoke execute on function public.resolve_reports(text, uuid, text) from public, anon;
grant execute on function public.community_reports(uuid) to authenticated;
grant execute on function public.resolve_reports(text, uuid, text) to authenticated;
revoke execute on function public.auto_hide_reported() from public, anon, authenticated;

commit;
