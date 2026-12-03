-- Persistent, server-side rate limits for native authentication endpoints.
-- Raw IPs and usernames are never stored; only SHA-256 key digests are persisted.
CREATE TABLE IF NOT EXISTS private.auth_rate_limits (
  rate_key text PRIMARY KEY,
  window_started_at timestamptz NOT NULL,
  attempts integer NOT NULL CHECK (attempts >= 1),
  updated_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE private.auth_rate_limits ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE private.auth_rate_limits FROM PUBLIC, anon, authenticated;

CREATE OR REPLACE FUNCTION public.consume_auth_rate_limit(
  p_scope text,
  p_key_hash text,
  p_max_attempts integer,
  p_window_seconds integer
)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_allowed boolean;
  v_now timestamptz := clock_timestamp();
  v_rate_key text;
BEGIN
  IF p_scope NOT IN ('username-login-ip', 'username-login-user', 'username-recovery-ip', 'username-recovery-identifier')
     OR p_key_hash !~ '^[a-f0-9]{64}$'
     OR p_max_attempts < 1 OR p_max_attempts > 100
     OR p_window_seconds < 1 OR p_window_seconds > 3600 THEN
    RAISE EXCEPTION 'Invalid rate-limit parameters.' USING ERRCODE = '22023';
  END IF;

  v_rate_key := p_scope || ':' || p_key_hash;

  INSERT INTO private.auth_rate_limits AS current_limit
    (rate_key, window_started_at, attempts, updated_at)
  VALUES
    (v_rate_key, v_now, 1, v_now)
  ON CONFLICT (rate_key) DO UPDATE
    SET window_started_at = CASE
          WHEN current_limit.window_started_at <= v_now - make_interval(secs => p_window_seconds)
            THEN v_now
          ELSE current_limit.window_started_at
        END,
        attempts = CASE
          WHEN current_limit.window_started_at <= v_now - make_interval(secs => p_window_seconds)
            THEN 1
          ELSE current_limit.attempts + 1
        END,
        updated_at = v_now
  RETURNING attempts <= p_max_attempts INTO v_allowed;

  DELETE FROM private.auth_rate_limits
  WHERE updated_at < v_now - interval '2 days';

  RETURN v_allowed;
END;
$function$;

REVOKE ALL ON FUNCTION public.consume_auth_rate_limit(text, text, integer, integer) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.consume_auth_rate_limit(text, text, integer, integer) TO service_role;
