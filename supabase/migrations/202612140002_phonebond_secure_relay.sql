-- Complete zero-cost relay metadata schema. Keep plaintext and private/public signing
-- key material out of this database. Public identity keysets may be stored at bounded size.

create table if not exists public.users (
    id uuid primary key default gen_random_uuid(),
    created_at timestamptz not null default now(),
    revoked_at timestamptz
);

create table if not exists public.devices (
    id uuid primary key,
    user_id uuid not null references public.users(id) on delete restrict,
    name text not null check (char_length(name) between 1 and 64),
    public_hybrid_keyset bytea not null check (octet_length(public_hybrid_keyset) between 32 and 16384),
    public_signing_keyset bytea not null check (octet_length(public_signing_keyset) between 32 and 16384),
    credential_hash bytea not null unique check (octet_length(credential_hash) = 32),
    key_version integer not null default 1 check (key_version between 1 and 1000),
    fcm_token_hash bytea check (octet_length(fcm_token_hash) = 32),
    last_seen_at timestamptz,
    revoked_at timestamptz,
    created_at timestamptz not null default now()
);

create table if not exists public.device_pairs (
    id uuid primary key default gen_random_uuid(),
    initiator_device_id uuid not null references public.devices(id) on delete restrict,
    responder_device_id uuid not null references public.devices(id) on delete restrict,
    initiator_confirmed_at timestamptz,
    responder_confirmed_at timestamptz,
    safety_fingerprint text not null check (char_length(safety_fingerprint) between 11 and 29),
    pairing_session_id uuid not null unique,
    revoked_at timestamptz,
    created_at timestamptz not null default now(),
    check (initiator_device_id <> responder_device_id)
);

create table if not exists public.encrypted_messages (
    id uuid primary key,
    sender_device_id uuid not null references public.devices(id) on delete restrict,
    recipient_device_id uuid not null references public.devices(id) on delete restrict,
    sender_key_version integer not null check (sender_key_version between 1 and 1000),
    recipient_key_version integer not null check (recipient_key_version between 1 and 1000),
    message_type text not null check (char_length(message_type) between 1 and 64),
    metadata bytea not null check (octet_length(metadata) <= 16384),
    ciphertext bytea not null check (octet_length(ciphertext) between 1 and 1052672),
    signature bytea not null check (octet_length(signature) between 1 and 1024),
    issued_at timestamptz not null,
    expires_at timestamptz not null,
    received_at timestamptz,
    acknowledged_at timestamptz,
    created_at timestamptz not null default now(),
    check (expires_at > issued_at),
    unique (sender_device_id, id)
);

create index if not exists encrypted_messages_pending_idx
    on public.encrypted_messages(recipient_device_id, expires_at)
    where acknowledged_at is null;

create table if not exists public.device_settings (
    device_id uuid primary key references public.devices(id) on delete cascade,
    retention_days integer not null default 30 check (retention_days between 1 and 365),
    sync_history boolean not null default false,
    exclude_sensitive boolean not null default true,
    updated_at timestamptz not null default now()
);

alter table public.users enable row level security;
alter table public.devices enable row level security;
alter table public.device_pairs enable row level security;
alter table public.encrypted_messages enable row level security;
alter table public.device_settings enable row level security;

revoke all on public.users, public.devices, public.device_pairs,
    public.encrypted_messages, public.device_settings
    from anon, authenticated;

grant select, insert, update, delete on public.users, public.devices,
    public.device_pairs, public.encrypted_messages, public.device_settings
    to service_role;

create or replace function public.enqueue_encrypted_message(
    p_id uuid,
    p_sender_device_id uuid,
    p_recipient_device_id uuid,
    p_sender_key_version integer,
    p_recipient_key_version integer,
    p_message_type text,
    p_metadata bytea,
    p_ciphertext bytea,
    p_signature bytea,
    p_issued_at timestamptz,
    p_expires_at timestamptz
)
returns table (message_id uuid, duplicate boolean)
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
declare
    v_inserted boolean;
begin
    if p_id is null or p_sender_device_id is null or p_recipient_device_id is null
       or p_sender_device_id = p_recipient_device_id
       or p_sender_key_version < 1 or p_recipient_key_version < 1
       or p_message_type is null or char_length(p_message_type) > 64
       or octet_length(p_metadata) > 16384
       or octet_length(p_ciphertext) not between 1 and 1052672
       or octet_length(p_signature) not between 1 and 1024
       or p_expires_at <= p_issued_at
       or p_expires_at > p_issued_at + interval '24 hours'
       or p_expires_at <= now()
    then
        raise exception using errcode = '22023', message = 'invalid encrypted message';
    end if;

    insert into public.encrypted_messages (
        id, sender_device_id, recipient_device_id, sender_key_version,
        recipient_key_version, message_type, metadata, ciphertext, signature,
        issued_at, expires_at
    ) values (
        p_id, p_sender_device_id, p_recipient_device_id, p_sender_key_version,
        p_recipient_key_version, p_message_type, p_metadata, p_ciphertext, p_signature,
        p_issued_at, p_expires_at
    )
    on conflict (sender_device_id, id) do nothing;

    v_inserted = found;
    return query select p_id, not v_inserted;
end;
$$;

revoke all on function public.enqueue_encrypted_message(
    uuid, uuid, uuid, integer, integer, text, bytea, bytea, bytea, timestamptz, timestamptz
) from public, anon, authenticated;
grant execute on function public.enqueue_encrypted_message(
    uuid, uuid, uuid, integer, integer, text, bytea, bytea, bytea, timestamptz, timestamptz
) to service_role;
