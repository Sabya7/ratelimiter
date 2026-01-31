-- Sliding/fixed window: read counter and expires_at; if expired init; increment; return state.
-- KEYS[1] = rate limit counter key (e.g. rl:ip:1.2.3.4:default:c)
-- KEYS[2] = expires_at key (e.g. rl:ip:1.2.3.4:default:exp)
-- ARGV[1] = current_time (epoch seconds), ARGV[2] = limit, ARGV[3] = window_seconds
-- Returns: allowed (1/0), limit, remaining, reset_at, reset_in_seconds
local rate_limit_key = KEYS[1]
local expires_at_key = KEYS[2]
local current_time = tonumber(ARGV[1])
local limit = tonumber(ARGV[2])
local window_seconds = tonumber(ARGV[3])

local expires_at_val = redis.call("GET", expires_at_key)
if not expires_at_val or tonumber(expires_at_val) < current_time then
  local next_expires_at = current_time + window_seconds
  redis.call("SET", rate_limit_key, 0)
  redis.call("SET", expires_at_key, tostring(next_expires_at))
  redis.call("EXPIREAT", rate_limit_key, next_expires_at + 1)
  redis.call("EXPIREAT", expires_at_key, next_expires_at + 1)
  expires_at_val = tostring(next_expires_at)
end
local count = redis.call("INCR", rate_limit_key)
local reset_at = tonumber(expires_at_val)
local reset_in_seconds = math.max(0, reset_at - current_time)
if count > limit then
  return {0, limit, 0, reset_at, reset_in_seconds}
else
  return {1, limit, limit - count, reset_at, reset_in_seconds}
end
