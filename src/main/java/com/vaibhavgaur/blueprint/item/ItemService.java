package com.vaibhavgaur.blueprint.item;

import com.vaibhavgaur.blueprint.common.error.NotFoundException;
import com.vaibhavgaur.blueprint.item.ItemDtos.ItemRequest;
import com.vaibhavgaur.blueprint.item.ItemDtos.ItemResponse;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ItemService {

	static final String CACHE = "items";

	private final ItemRepository repository;

	public ItemService(ItemRepository repository) {
		this.repository = repository;
	}

	@Transactional
	public ItemResponse create(ItemRequest request) {
		Item saved = repository.save(new Item(request.name(), request.description(), request.priceCents()));
		return ItemResponse.from(saved);
	}

	/** Read-through cache: the first read goes to Postgres, later reads are served from Redis until TTL or eviction. */
	@Cacheable(cacheNames = CACHE, key = "#id")
	@Transactional(readOnly = true)
	public ItemResponse get(long id) {
		return repository.findById(id).map(ItemResponse::from).orElseThrow(() -> new NotFoundException("item", id));
	}

	@Transactional(readOnly = true)
	public Page<ItemResponse> list(Pageable pageable) {
		return repository.findAll(pageable).map(ItemResponse::from);
	}

	@CachePut(cacheNames = CACHE, key = "#id")
	@Transactional
	public ItemResponse update(long id, ItemRequest request) {
		Item item = repository.findById(id).orElseThrow(() -> new NotFoundException("item", id));
		item.update(request.name(), request.description(), request.priceCents());
		return ItemResponse.from(repository.saveAndFlush(item));
	}

	@CacheEvict(cacheNames = CACHE, key = "#id")
	@Transactional
	public void delete(long id) {
		if (!repository.existsById(id)) {
			throw new NotFoundException("item", id);
		}
		repository.deleteById(id);
	}

}
