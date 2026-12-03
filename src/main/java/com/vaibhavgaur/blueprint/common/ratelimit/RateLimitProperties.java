package com.vaibhavgaur.blueprint.common.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.rate-limit")
public record RateLimitProperties(boolean enabled, int requestsPerMinute) {

	public RateLimitProperties {
		if (requestsPerMinute <= 0) {
			requestsPerMinute = 120;
		}
	}

}
