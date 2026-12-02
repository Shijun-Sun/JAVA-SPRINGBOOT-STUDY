package com.study.lab.persistence.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.study.lab.persistence.entity.Spu;
import com.study.lab.persistence.mapper.SpuMapper;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 用最小端点演示 MyBatis-Plus 的核心能力。
 * 观察生成的 SQL：application.yml 里开了 StdOutImpl 日志，控制台会打印每条 SQL。
 */
@RestController
public class SpuController {

    private final SpuMapper spuMapper;

    public SpuController(SpuMapper spuMapper) {
        this.spuMapper = spuMapper;
    }

    /** 单表查询：selectById 免写 SQL。 */
    @GetMapping("/spu/{id}")
    public Spu getById(@PathVariable Long id) {
        return spuMapper.selectById(id);
    }

    /** 新增：insert 免写 SQL；status/created_at/version 用 DB 默认值。返回带上自增 id。 */
    @PostMapping("/spu")
    public Spu create(@RequestParam String name,
                      @RequestParam String brand,
                      @RequestParam Long categoryId) {
        Spu spu = new Spu();
        spu.setName(name);
        spu.setBrand(brand);
        spu.setCategoryId(categoryId);
        spuMapper.insert(spu);          // 执行后 spu.id 会被回填
        return spu;
    }

    /**
     * 条件查询 + 物理分页：LambdaQueryWrapper 拼 WHERE，selectPage 生成 LIMIT + count。
     * 例：GET /spu/page?categoryId=3&status=1&page=1&size=5
     */
    @GetMapping("/spu/page")
    public Map<String, Object> page(@RequestParam(required = false) Long categoryId,
                                    @RequestParam(required = false) Integer status,
                                    @RequestParam(defaultValue = "1") long page,
                                    @RequestParam(defaultValue = "5") long size) {
        LambdaQueryWrapper<Spu> wrapper = new LambdaQueryWrapper<Spu>()
                .eq(categoryId != null, Spu::getCategoryId, categoryId)   // 条件为真才拼这一段
                .eq(status != null, Spu::getStatus, status)
                .orderByDesc(Spu::getCreatedAt);

        Page<Spu> result = spuMapper.selectPage(Page.of(page, size), wrapper);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("total", result.getTotal());       // 插件自动补的 count
        body.put("pages", result.getPages());
        body.put("current", result.getCurrent());
        body.put("records", result.getRecords());
        return body;
    }

    /**
     * 乐观锁更新：带 version 更新 name。version 匹配才更新成功（affected=1），
     * 被别人改过则 version 不匹配、更新 0 行（affected=0）= 检测到并发冲突。
     * 例：PUT /spu/1?name=新名字&version=1
     */
    @PutMapping("/spu/{id}")
    public Map<String, Object> update(@PathVariable Long id,
                                      @RequestParam String name,
                                      @RequestParam Long version) {
        Spu spu = new Spu();
        spu.setId(id);
        spu.setName(name);
        spu.setVersion(version);        // @Version：会进 WHERE，匹配才更新
        int affected = spuMapper.updateById(spu);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("affectedRows", affected);
        body.put("success", affected == 1);
        body.put("hint", affected == 1 ? "更新成功，version 已 +1" : "version 不匹配，可能已被并发修改（乐观锁冲突）");
        return body;
    }

    /** 物理删除：deleteById。 */
    @DeleteMapping("/spu/{id}")
    public Map<String, Object> delete(@PathVariable Long id) {
        int affected = spuMapper.deleteById(id);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("affectedRows", affected);
        return body;
    }
}
