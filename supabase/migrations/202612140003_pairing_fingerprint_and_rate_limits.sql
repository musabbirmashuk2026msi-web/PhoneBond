alter table public.pairing_sessions
    add column if not exists initiator_safety_fingerprint text,
    add column if not exists responder_safety_fingerprint text;

alter table public.pairing_sessions
    add constraint pairing_initiator_fingerprint_shape
        check (initiator_safety_fingerprint is null or initiator_safety_fingerprint ~ '^[0-9]{3} [0-9]{3} [0-9]{3}$'),
    add constraint pairing_responder_fingerprint_shape
        check (responder_safety_fingerprint is null or responder_safety_fingerprint ~ '^[0-9]{3} [0-9]{3} [0-9]{3}$');

create table if not exists public.device_rate_limits (
    device_id uuid not null,
    operation text not null check (char_length(operation) between 1 and 64),
    window_start timestamptz not null,
    hits integer not null check (hits > 0),
    primary key (device_id, operation, window_start)
);

alter table public.device_rate_limits enable row level security;
revoke all on public.device_rate_limits from anon, authenticated;
grant select, insert, update, delete on public.device_rate_limits to service_role;

create or replace function public.consume_device_rate_limit(
    p_device_id uuid,
    p_operation text,
    p_limit integer,
    p_window_seconds integer
)
returns boolean
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
declare
    v_window timestamptz;
    v_hits integer;
begin
    if p_device_id is null or p_operation is null
       or char_length(p_operation) not between 1 and 64
       or p_limit not between 1 and 10000
       or p_window_seconds not between 1 and 86400
    then
        raise exception using errcode = '22023', message = 'invalid rate limit parameters';
    end if;

    v_window := to_timestamp(
        floor(extract(epoch from clock_timestamp()) / p_window_seconds) * p_window_seconds
    );
    insert into public.device_rate_limits(device_id, operation, window_start, hits)
    values (p_device_id, p_operation, v_window, 1)
    on conflict (device_id, operation, window_start)
    do update set hits = public.device_rate_limits.hits + 1
      where public.device_rate_limits.hits < p_limit
    returning hits into v_hits;

    return found;
end;
$$;

revoke all on function public.consume_device_rate_limit(uuid, text, integer, integer)
    from public, anon, authenticated;
grant execute on function public.consume_device_rate_limit(uuid, text, integer, integer)
    to service_role;

create or replace function public.confirm_pairing_session(
    p_pairing_id uuid,
    p_device_id uuid,
    p_safety_fingerprint text
)
returns text
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
declare
    v_session public.pairing_sessions%rowtype;
begin
    if p_pairing_id is null or p_device_id is null
       or p_safety_fingerprint !~ '^[0-9]{3} [0-9]{3} [0-9]{3}$'
    then
        raise exception using errcode = '22023', message = 'invalid confirmation';
    end if;

    select * into v_session
      from public.pairing_sessions
     where id = p_pairing_id
       and expires_at > now()
       and status = 'claimed'
     for update;
    if not found then
        raise exception using errcode = '22023', message = 'pairing is unavailable';
    end if;
    if p_device_id <> v_session.initiator_device_id
       and p_device_id <> v_session.responder_device_id
    then
        raise exception using errcode = '42501', message = 'device is not a participant';
    end if;

    if p_device_id = v_session.initiator_device_id then
        if v_session.initiator_safety_fingerprint is not null
           and v_session.initiator_safety_fingerprint <> p_safety_fingerprint
        then
            update public.pairing_sessions set status = 'cancelled', updated_at = now()
             where id = p_pairing_id;
            return 'cancelled';
        end if;
        update public.pairing_sessions
           set initiator_safety_fingerprint = p_safety_fingerprint,
               initiator_confirmed_at = coalesce(initiator_confirmed_at, now()),
               updated_at = now()
         where id = p_pairing_id;
    else
        if v_session.responder_safety_fingerprint is not null
           and v_session.responder_safety_fingerprint <> p_safety_fingerprint
        then
            update public.pairing_sessions set status = 'cancelled', updated_at = now()
             where id = p_pairing_id;
            return 'cancelled';
        end if;
        update public.pairing_sessions
           set responder_safety_fingerprint = p_safety_fingerprint,
               responder_confirmed_at = coalesce(responder_confirmed_at, now()),
               updated_at = now()
         where id = p_pairing_id;
    end if;

    select * into v_session from public.pairing_sessions where id = p_pairing_id;
    if v_session.initiator_confirmed_at is not null
       and v_session.responder_confirmed_at is not null
    then
        if v_session.initiator_safety_fingerprint <> v_session.responder_safety_fingerprint then
            update public.pairing_sessions set status = 'cancelled', updated_at = now()
             where id = p_pairing_id;
            return 'cancelled';
        end if;
        update public.pairing_sessions set status = 'confirmed', updated_at = now()
         where id = p_pairing_id;
        insert into public.device_pairs(
            initiator_device_id, responder_device_id, initiator_confirmed_at,
            responder_confirmed_at, safety_fingerprint, pairing_session_id
        ) values (
            v_session.initiator_device_id, v_session.responder_device_id,
            v_session.initiator_confirmed_at, v_session.responder_confirmed_at,
            v_session.initiator_safety_fingerprint, v_session.id
        )
        on conflict (pairing_session_id) do nothing;
        return 'confirmed';
    end if;
    return 'claimed';
end;
$$;

revoke all on function public.confirm_pairing_session(uuid, uuid, text)
    from public, anon, authenticated;
grant execute on function public.confirm_pairing_session(uuid, uuid, text)
    to service_role;
