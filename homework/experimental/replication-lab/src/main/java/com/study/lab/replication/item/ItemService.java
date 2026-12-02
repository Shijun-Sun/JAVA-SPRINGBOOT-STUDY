package com.study.lab.replication.item;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;

@Service
public class ItemService {

    private final ItemRepository repository;

    public ItemService(ItemRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public long create(String name, int stock) {
        return repository.insert(name, stock);
    }

    @Transactional(readOnly = true)
    public Optional<Item> get(long id) {
        return repository.findById(id);
    }

    /** 读事务里问一下"我连的是谁"。起点里它和写事务连的是同一台库。 */
    @Transactional(readOnly = true)
    public Map<String, Object> whoAmIInReadTx() {
        return repository.whoAmI();
    }

    /** 写事务里问一下"我连的是谁"。 */
    @Transactional
    public Map<String, Object> whoAmIInWriteTx() {
        return repository.whoAmI();
    }
}
