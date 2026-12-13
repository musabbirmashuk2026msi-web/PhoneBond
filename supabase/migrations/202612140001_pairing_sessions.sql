-- PhoneBond pairing session foundation.
-- Apply only after reviewing the ownership/authentication model in docs/backend/PAIRING_CONTRACT.md.
-- Pairing tokens are hashed by the Edge Function before they reach this database.

create schema if not exists extensions;
create extension if not exists pgcrypto with schema extensions;

create table if not exists public.pairing_sessions (
    id uuid primary key default gen_random_uuid(),
    initiator_device_id uuid not null,
    responder_device_id uuid,
    token_hash bytea not null unique check (octet_length(token_hash) = 32),
    initiator_public_key bytea not null check (octet_length(initiator_public_key) between 32 and 512),
    responder_public_key bytea,
    status text not null default 'pending'
        check (status in ('pending', 'claimed', 'confirmed', 'expired', 'cancelled')),
    initiator_confirmed_at timestamptz,
    responder_confirmed_at timestamptz,
    expires_at timestamptz not null,
    claimed_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint pairing_expiry_after_creation check (expires_at > created_at),
    constraint pairing_responder_key_pair check (
        (responder_device_id is null and responder_public_key is null)
        or (responder_device_id is not null and responder_public_key is not null)
    )
);

create index if not exists pairing_sessions_expiry_idx
    on public.pairing_sessions (expires_at)
    where status in ('pending', 'claimed');

alter table public.pairing_sessions enable row level security;
revoke all on public.pairing_sessions from anon, authenticated;
grant select, insert, update, delete on public.pairing_sessions to service_role;

-- Atomic one-time token claim. The Edge Function must hash the presented token
-- with SHA-256 and call this RPC using the service-role key kept server-side.
create or replace function public.claim_pairing_token(
    p_token_hash bytea,
    p_responder_device_id uuid,
    p_responder_public_key bytea
)
returns table (
    pairing_id uuid,
    initiator_device_id uuid,
    initiator_public_key bytea,
    expires_at timestamptz
)
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
declare
    v_session public.pairing_sessions%rowtype;
begin
    if p_token_hash is null or octet_length(p_token_hash) <> 32 then
        raise exception using errcode = '22023', message = 'invalid pairing token hash';
    end if;
    if p_responder_device_id is null or p_responder_public_key is null
       or octet_length(p_responder_public_key) < 32
       or octet_length(p_responder_public_key) > 512 then
        raise exception using errcode = '22023', message = 'invalid responder parameters';
    end if;

    select * into v_session
      from public.pairing_sessions
     where token_hash = p_token_hash
       and status = 'pending'
       and responder_device_id is null
       and expires_at > now()
     for update;

    if not found then
        return;
    end if;

    update public.pairing_sessions
       set responder_device_id = p_responder_device_id,
           responder_public_key = p_responder_public_key,
           status = 'claimed',
           claimed_at = now(),
           updated_at = now()
     where id = v_session.id;

    return query
    select v_session.id, v_session.initiator_device_id,
           v_session.initiator_public_key, v_session.expires_at;
end;
$$;

revoke all on function public.claim_pairing_token(bytea, uuid, bytea) from public, anon, authenticated;
grant execute on function public.claim_pairing_token(bytea, uuid, bytea) to service_role;

comment on function public.claim_pairing_token(bytea, uuid, bytea) is
'Atomically claims a pending, unexpired pairing token. Service-role Edge Function only.';
