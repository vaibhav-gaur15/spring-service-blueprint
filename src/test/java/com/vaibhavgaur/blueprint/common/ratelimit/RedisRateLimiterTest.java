package com.vaibhavgaur.blueprint.common.ratelimit;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class RedisRateLimiterTest {

	private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
	private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
	// 10:00:15 UTC -> 45 seconds left in the current one-minute window.
	private final Clock clock = Clock.fixed(Instant.parse("2026-12-03T10:00:15Z"), ZoneOffset.UTC);
	private final RedisRateLimiter limiter = new RedisRateLimiter(redis, new RateLimitProperties(true, 3), meters,
			clock);

	@SuppressWarnings("unchecked")
	private void redisReturns(long count) {
		given(redis.execute(any(RedisScript.class), anyList(), any(Object[].class))).willReturn(count);
	}

	@Test
	void allowsUpToTheLimit() {
		redisReturns(3);
		RedisRateLimiter.Decision d = limiter.check("1.2.3.4");
		assertThat(d.allowed()).isTrue();
		assertThat(d.remaining()).isZero();
		assertThat(d.resetSeconds()).isEqualTo(45);
	}

	@Test
	void blocksAboveTheLimit() {
		redisReturns(4);
		assertThat(limiter.check("1.2.3.4").allowed()).isFalse();
	}

	@Test
	@SuppressWarnings("unchecked")
	void keyIsScopedToClientAndWindow() {
		redisReturns(1);
		limiter.check("1.2.3.4");
		long window = clock.instant().getEpochSecond() / 60;
		verify(redis).execute(any(RedisScript.class), eq(List.of("blueprint:rl:1.2.3.4:" + window)), eq("60"));
	}

	@Test
	@SuppressWarnings("unchecked")
	void failsOpenAndCountsWhenRedisIsDown() {
		given(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
				.willThrow(new RedisConnectionFailureException("connection refused"));

		assertThat(limiter.check("1.2.3.4").allowed()).isTrue();
		assertThat(meters.counter("ratelimit.fail_open").count()).isEqualTo(1.0);
	}

}
