package com.vaibhavgaur.blueprint.common.cache;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Configuration;

/**
 * The cache is an optimisation, not a source of truth. If Redis is down, cache reads and writes are logged,
 * counted and skipped, and the request is served from Postgres (slower, but still correct).
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

	private static final Logger log = LoggerFactory.getLogger(CacheConfig.class);

	private final Counter cacheErrors;

	public CacheConfig(MeterRegistry meters) {
		this.cacheErrors = Counter.builder("cache.errors")
				.description("Cache operations skipped because the cache store failed")
				.register(meters);
	}

	@Override
	public CacheErrorHandler errorHandler() {
		return new CacheErrorHandler() {
			@Override
			public void handleCacheGetError(RuntimeException ex, Cache cache, Object key) {
				skip("get", cache, ex);
			}

			@Override
			public void handleCachePutError(RuntimeException ex, Cache cache, Object key, Object value) {
				skip("put", cache, ex);
			}

			@Override
			public void handleCacheEvictError(RuntimeException ex, Cache cache, Object key) {
				// A failed evict can leave a stale entry for up to the TTL (60s). That bounded staleness
				// is the accepted trade-off; the TTL is the safety net.
				skip("evict", cache, ex);
			}

			@Override
			public void handleCacheClearError(RuntimeException ex, Cache cache) {
				skip("clear", cache, ex);
			}
		};
	}

	private void skip(String op, Cache cache, RuntimeException ex) {
		cacheErrors.increment();
		log.warn("Cache {} on '{}' failed, falling back to the database: {}", op, cache.getName(), ex.getMessage());
	}

}
