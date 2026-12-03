-- Supports bounded cleanup of expired persistent authentication rate-limit buckets.
CREATE INDEX IF NOT EXISTS auth_rate_limits_updated_at_idx
  ON private.auth_rate_limits(updated_at);
