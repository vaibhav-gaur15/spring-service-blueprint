package com.vaibhavgaur.blueprint.item;

import com.vaibhavgaur.blueprint.common.error.NotFoundException;
import com.vaibhavgaur.blueprint.common.ratelimit.RedisRateLimiter;
import com.vaibhavgaur.blueprint.common.ratelimit.RedisRateLimiter.Decision;
import com.vaibhavgaur.blueprint.item.ItemDtos.ItemRequest;
import com.vaibhavgaur.blueprint.item.ItemDtos.ItemResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ItemController.class)
class ItemControllerTest {

	@Autowired
	MockMvc mvc;

	@MockitoBean
	ItemService service;

	@MockitoBean
	RedisRateLimiter limiter;

	@BeforeEach
	void allowAll() {
		given(limiter.check(anyString())).willReturn(new Decision(true, 120, 119, 60));
	}

	@Test
	void createReturns201WithLocation() throws Exception {
		given(service.create(any(ItemRequest.class)))
				.willReturn(new ItemResponse(7L, "pen", null, 1500, 0, Instant.now(), Instant.now()));

		mvc.perform(post("/api/v1/items").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"name":"pen","priceCents":1500}"""))
				.andExpect(status().isCreated())
				.andExpect(header().string("Location", matchesPattern(".*/api/v1/items/7")))
				.andExpect(jsonPath("$.id").value(7));
	}

	@Test
	void invalidBodyReturnsProblemWithFieldErrors() throws Exception {
		mvc.perform(post("/api/v1/items").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"name":"","priceCents":-1}"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.name").exists())
				.andExpect(jsonPath("$.errors.priceCents").exists());
	}

	@Test
	void missingItemReturns404Problem() throws Exception {
		given(service.get(99L)).willThrow(new NotFoundException("item", 99L));

		mvc.perform(get("/api/v1/items/99"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404));
	}

	@Test
	void blockedClientGets429WithRetryAfter() throws Exception {
		given(limiter.check(anyString())).willReturn(new Decision(false, 120, 0, 42));

		mvc.perform(get("/api/v1/items/1"))
				.andExpect(status().isTooManyRequests())
				.andExpect(header().string("Retry-After", "42"));
	}

	@Test
	void requestIdIsEchoedWhenSafeAndReplacedWhenNot() throws Exception {
		given(service.get(1L)).willReturn(new ItemResponse(1L, "pen", null, 1, 0, Instant.now(), Instant.now()));

		mvc.perform(get("/api/v1/items/1").header("X-Request-Id", "abc-123"))
				.andExpect(header().string("X-Request-Id", "abc-123"));

		mvc.perform(get("/api/v1/items/1").header("X-Request-Id", "bad\nINFO forged log line"))
				.andExpect(header().string("X-Request-Id", matchesPattern("[0-9a-f-]{36}")));
	}

}
