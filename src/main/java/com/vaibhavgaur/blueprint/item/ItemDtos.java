package com.vaibhavgaur.blueprint.item;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.io.Serializable;
import java.time.Instant;

public final class ItemDtos {

	private ItemDtos() {
	}

	public record ItemRequest(
			@NotBlank @Size(max = 120) String name,
			@Size(max = 1000) String description,
			@PositiveOrZero long priceCents) {
	}

	/** Serializable because it is stored in the Redis cache. */
	public record ItemResponse(
			Long id,
			String name,
			String description,
			long priceCents,
			long version,
			Instant createdAt,
			Instant updatedAt) implements Serializable {

		static ItemResponse from(Item item) {
			return new ItemResponse(item.getId(), item.getName(), item.getDescription(), item.getPriceCents(),
					item.getVersion(), item.getCreatedAt(), item.getUpdatedAt());
		}
	}

}
