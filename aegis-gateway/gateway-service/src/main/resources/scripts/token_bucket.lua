-- Atomic Token Bucket Rate Limiter (Clock-skew safe using Redis TIME)
-- KEYS[1] = bucket key
-- ARGV[1] = capacity (max burst tokens)
-- ARGV[2] = refill_rate_per_ms (tokens added per millisecond)
-- ARGV[3] = requested tokens (usually 1)
-- ARGV[4] = ttl_seconds

local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local refill_rate_per_ms = tonumber(ARGV[2])
local requested = tonumber(ARGV[3])
local ttl_seconds = tonumber(ARGV[4])

local redis_time = redis.call('TIME')
local now_sec = tonumber(redis_time[1])
local now_ms = now_sec * 1000 + math.floor(tonumber(redis_time[2]) / 1000)

local state = redis.call('HMGET', key, 'tokens', 'last_refill')
local tokens = tonumber(state[1])
local last_refill = tonumber(state[2])

if tokens == nil or last_refill == nil then
    tokens = capacity
    last_refill = now_ms
else
    local elapsed_ms = math.max(0, now_ms - last_refill)
    local refilled = elapsed_ms * refill_rate_per_ms
    tokens = math.min(capacity, tokens + refilled)
    last_refill = now_ms
end

local allowed = 0
local retry_after = 0

if tokens >= requested then
    allowed = 1
    tokens = tokens - requested
else
    allowed = 0
    local deficit = requested - tokens
    retry_after = math.max(1, math.ceil((deficit / refill_rate_per_ms) / 1000))
end

local tokens_to_full = math.max(0, capacity - tokens)
local seconds_to_full = math.ceil((tokens_to_full / refill_rate_per_ms) / 1000)
local reset_epoch = now_sec + seconds_to_full

redis.call('HSET', key, 'tokens', tostring(tokens), 'last_refill', tostring(last_refill))
redis.call('EXPIRE', key, ttl_seconds)

return { allowed, math.floor(tokens), reset_epoch, retry_after }
