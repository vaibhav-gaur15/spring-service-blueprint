package com.vaibhavgaur.blueprint.item;

import com.jayway.jsonpath.JsonPath;
import com.vaibhavgaur.blueprint.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Full stack against real Postgres (Flyway-migrated) and real Redis. Skipped when Docker is not available. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class ItemApiIntegrationTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	StringRedisTemplate redis;

	@Test
	void fullLifecycleWithReadThroughCache() throws Exception {
		String body = mvc.perform(post("/api/v1/items").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"name":"notebook","description":"A5, dotted","priceCents":24900}"""))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		long id = ((Number) JsonPath.read(body, "$.id")).longValue();

		mvc.perform(get("/api/v1/items/{id}", id))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("notebook"));
		assertThat(redis.hasKey("blueprint:cache:items::" + id)).as("GET populates the cache").isTrue();

		mvc.perform(put("/api/v1/items/{id}", id).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"name":"notebook","description":"A5, dotted","priceCents":19900}"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.version").value(1));

		mvc.perform(get("/api/v1/items/{id}", id))
				.andExpect(jsonPath("$.priceCents").value(19900));

		mvc.perform(delete("/api/v1/items/{id}", id)).andExpect(status().isNoContent());
		assertThat(redis.hasKey("blueprint:cache:items::" + id)).as("DELETE evicts the cache").isFalse();
		mvc.perform(get("/api/v1/items/{id}", id)).andExpect(status().isNotFound());
	}

	@Test
	void listIsPagedAndSizeIsCapped() throws Exception {
		mvc.perform(get("/api/v1/items").param("size", "10000"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.size").value(100));
	}

}
