-- Atomic Sliding Window Counter Rate Limiter (O(1) memory, clock-skew safe)
-- KEYS[1] = base key prefix
-- ARGV[1] = max requests per window
-- ARGV[2] = window size in milliseconds

local base_key = KEYS[1]
local limit = tonumber(ARGV[1])
local window_ms = tonumber(ARGV[2])

local redis_time = redis.call('TIME')
local now_ms = tonumber(redis_time[1]) * 1000 + math.floor(tonumber(redis_time[2]) / 1000)

local current_window = math.floor(now_ms / window_ms)
local prev_window = current_window - 1

local curr_key = base_key .. ':' .. tostring(current_window)
local prev_key = base_key .. ':' .. tostring(prev_window)

local curr_count = tonumber(redis.call('GET', curr_key) or '0')
local prev_count = tonumber(redis.call('GET', prev_key) or '0')

local elapsed_in_window = now_ms % window_ms
local prev_weight = (window_ms - elapsed_in_window) / window_ms
local estimated_count = (prev_count * prev_weight) + curr_count

local reset_epoch = math.ceil(((current_window + 1) * window_ms) / 1000)
local allowed = 0
local remaining = 0
local retry_after = 0

if estimated_count + 1 <= limit then
    allowed = 1
    curr_count = redis.call('INCR', curr_key)
    local ttl_seconds = math.ceil((window_ms * 2) / 1000) + 1
    redis.call('EXPIRE', curr_key, ttl_seconds)
    local updated_estimate = (prev_count * prev_weight) + curr_count
    remaining = math.max(0, math.floor(limit - updated_estimate))
else
    allowed = 0
    remaining = 0
    retry_after = math.max(1, math.ceil((window_ms - elapsed_in_window) / 1000))
end

return { allowed, remaining, reset_epoch, retry_after }
