package com.vaibhavgaur.blueprint.common.web;

import com.vaibhavgaur.blueprint.common.ratelimit.RateLimitInterceptor;
import com.vaibhavgaur.blueprint.common.ratelimit.RateLimitProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class WebConfig implements WebMvcConfigurer {

	private final RateLimitInterceptor rateLimitInterceptor;

	public WebConfig(RateLimitInterceptor rateLimitInterceptor) {
		this.rateLimitInterceptor = rateLimitInterceptor;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		// Only the business API is limited; health checks and metrics scraping must never get a 429.
		registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/api/**");
	}

}
