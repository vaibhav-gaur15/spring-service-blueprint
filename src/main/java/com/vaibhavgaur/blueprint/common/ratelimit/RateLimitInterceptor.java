package com.vaibhavgaur.blueprint.common.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

@Component
public class RateLimitInterceptor implements HandlerInterceptor {

	private final RedisRateLimiter limiter;
	private final RateLimitProperties properties;

	public RateLimitInterceptor(RedisRateLimiter limiter, RateLimitProperties properties) {
		this.limiter = limiter;
		this.properties = properties;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
			throws IOException {
		if (!properties.enabled()) {
			return true;
		}
		// Keyed on the socket address, not X-Forwarded-For: a client can put anything in that header.
		// Behind a trusted proxy, configure server.forward-headers-strategy so getRemoteAddr() is the real client.
		RedisRateLimiter.Decision decision = limiter.check(request.getRemoteAddr());
		response.setHeader("X-RateLimit-Limit", String.valueOf(decision.limit()));
		response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));
		if (decision.allowed()) {
			return true;
		}
		response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
		response.setHeader("Retry-After", String.valueOf(decision.resetSeconds()));
		response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
		response.getWriter().write("""
				{"type":"about:blank","title":"Too Many Requests","status":429,"detail":"Rate limit exceeded"}""");
		return false;
	}

}
