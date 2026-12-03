package com.vaibhavgaur.blueprint.common.ratelimit;

import com.vaibhavgaur.blueprint.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.rate-limit.requests-per-minute=3")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class RateLimitIntegrationTest {

	@Autowired
	MockMvc mvc;

	@Test
	void fourthRequestInAWindowIsRejectedButHealthIsNeverLimited() throws Exception {
		for (int i = 0; i < 3; i++) {
			mvc.perform(get("/api/v1/items").with(r -> { r.setRemoteAddr("10.9.9.9"); return r; }))
					.andExpect(status().isOk());
		}
		mvc.perform(get("/api/v1/items").with(r -> { r.setRemoteAddr("10.9.9.9"); return r; }))
				.andExpect(status().isTooManyRequests());

		// A different client has its own budget.
		mvc.perform(get("/api/v1/items").with(r -> { r.setRemoteAddr("10.8.8.8"); return r; }))
				.andExpect(status().isOk());

		mvc.perform(get("/actuator/health").with(r -> { r.setRemoteAddr("10.9.9.9"); return r; }))
				.andExpect(status().isOk());
	}

}
