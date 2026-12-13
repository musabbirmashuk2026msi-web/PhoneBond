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
    if p_responder_device_id = v_session.initiator_device_id then
        raise exception using errcode = '22023', message = 'a device cannot pair with itself';
    end if;
    if not exists (
        select 1 from public.devices
         where id = v_session.initiator_device_id and revoked_at is null
    ) or not exists (
        select 1 from public.devices
         where id = p_responder_device_id and revoked_at is null
    ) then
        raise exception using errcode = '42501', message = 'pairing device is revoked';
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

revoke all on function public.claim_pairing_token(bytea, uuid, bytea)
    from public, anon, authenticated;
grant execute on function public.claim_pairing_token(bytea, uuid, bytea)
    to service_role;
