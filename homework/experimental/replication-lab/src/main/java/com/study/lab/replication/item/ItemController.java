package com.study.lab.replication.item;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 实验用端点，用来观察"这次请求到底落在主库还是从库"。非正式交付。
 */
@RestController
public class ItemController {

    private final ItemService service;

    public ItemController(ItemService service) {
        this.service = service;
    }

    @PostMapping("/items")
    public Map<String, Object> create(@RequestParam String name, @RequestParam(defaultValue = "1") int stock) {
        return Map.of("id", service.create(name, stock));
    }

    @GetMapping("/items/{id}")
    public ResponseEntity<Item> get(@PathVariable long id) {
        return service.get(id).map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/whoami/read")
    public Map<String, Object> whoAmIRead() {
        return service.whoAmIInReadTx();
    }

    @GetMapping("/whoami/write")
    public Map<String, Object> whoAmIWrite() {
        return service.whoAmIInWriteTx();
    }
}
