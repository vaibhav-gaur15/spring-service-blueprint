package com.vaibhavgaur.blueprint.common.ratelimit;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.List;

/**
 * Fixed-window rate limiter shared by every instance of the service, because the counter lives in Redis.
 *
 * <p>INCR and EXPIRE run in one Lua script, so they are atomic: two instances can never both see "first request"
 * and leave a key without a TTL.
 *
 * <p>If Redis is unreachable the limiter <b>fails open</b> (allows the request) and counts it in a metric.
 * For a public read API, losing rate limiting for a while is better than losing the whole API.
 * A payments endpoint might choose to fail closed instead.
 */
@Component
public class RedisRateLimiter {

	private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);

	private static final RedisScript<Long> INCR_WITH_TTL = RedisScript.of("""
			local count = redis.call('INCR', KEYS[1])
			if count == 1 then
			  redis.call('EXPIRE', KEYS[1], ARGV[1])
			end
			return count
			""", Long.class);

	private static final long WINDOW_SECONDS = 60;

	private final StringRedisTemplate redis;
	private final RateLimitProperties properties;
	private final Clock clock;
	private final Counter failOpen;

	@Autowired // two constructors: tell Spring which one to use (the other one lets tests pin the clock)
	public RedisRateLimiter(StringRedisTemplate redis, RateLimitProperties properties, MeterRegistry meters) {
		this(redis, properties, meters, Clock.systemUTC());
	}

	RedisRateLimiter(StringRedisTemplate redis, RateLimitProperties properties, MeterRegistry meters, Clock clock) {
		this.redis = redis;
		this.properties = properties;
		this.clock = clock;
		this.failOpen = Counter.builder("ratelimit.fail_open")
				.description("Requests allowed because Redis was unavailable")
				.register(meters);
	}

	public Decision check(String clientKey) {
		long window = clock.instant().getEpochSecond() / WINDOW_SECONDS;
		String key = "blueprint:rl:" + clientKey + ":" + window;
		try {
			Long count = redis.execute(INCR_WITH_TTL, List.of(key), String.valueOf(WINDOW_SECONDS));
			long used = count == null ? 0 : count;
			long remaining = Math.max(0, properties.requestsPerMinute() - used);
			long resetSeconds = WINDOW_SECONDS - (clock.instant().getEpochSecond() % WINDOW_SECONDS);
			return new Decision(used <= properties.requestsPerMinute(), properties.requestsPerMinute(), remaining,
					resetSeconds);
		}
		catch (DataAccessException ex) {
			failOpen.increment();
			log.warn("Rate limiter unavailable, allowing request: {}", ex.getMessage());
			return new Decision(true, properties.requestsPerMinute(), properties.requestsPerMinute(), WINDOW_SECONDS);
		}
	}

	public record Decision(boolean allowed, long limit, long remaining, long resetSeconds) {
	}

}
