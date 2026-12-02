package com.study.mall.product.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.study.mall.product.common.result.Page;
import com.study.mall.product.domain.entity.ProductEntity;
import com.study.mall.product.repository.mapper.ProductMapper;
import com.study.mall.product.repository.po.ProductPO;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * 基于 MySQL（MyBatis-Plus）的商品存储。事务边界在 Service 层，本类不加 @Transactional。
 */
@Repository
public class MybatisProductRepository implements ProductRepository {

    private final ProductMapper mapper;

    public MybatisProductRepository(ProductMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 写入后重新读取并返回，保证返回值就是数据库里实际存的值（价格小数位、时间精度都以库为准）。
     * sku 唯一键冲突时抛出 Spring 的 DuplicateKeyException，由 Service 转换成业务异常。
     */
    @Override
    public ProductEntity save(ProductEntity entity) {
        ProductPO po = toPO(entity);
        po.setId(null);
        mapper.insert(po);
        return findById(po.getId()).orElseThrow();
    }

    @Override
    public Optional<ProductEntity> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(MybatisProductRepository::toEntity);
    }

    /**
     * 物理分页 + 关键字过滤。page 从 0 开始（API 约定），MyBatis-Plus 的页码从 1 开始，在这里转换。
     * 按 id 升序，保证翻页顺序稳定。
     */
    @Override
    public Page<ProductEntity> findPage(String keyword, int page, int size) {
        LambdaQueryWrapper<ProductPO> wrapper = new LambdaQueryWrapper<ProductPO>()
                .orderByAsc(ProductPO::getId);
        if (keyword != null && !keyword.isBlank()) {
            String escaped = escapeLike(keyword);
            wrapper.and(w -> w.like(ProductPO::getName, escaped).or().like(ProductPO::getCategory, escaped));
        }
        // 页码转成 long 再 +1：page 是客户端传来的 int，Integer.MAX_VALUE + 1 会溢出
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<ProductPO> mpPage =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>((long) page + 1, size);
        mapper.selectPage(mpPage, wrapper);
        List<ProductEntity> items = mpPage.getRecords().stream().map(MybatisProductRepository::toEntity).toList();
        return Page.of(items, mpPage.getTotal(), page, size);
    }

    /**
     * 只更新名称、价格、分类和更新时间。sku、创建时间不允许被覆盖。
     */
    @Override
    public Optional<ProductEntity> update(Long id, ProductEntity entity) {
        int rows = mapper.update(null, new LambdaUpdateWrapper<ProductPO>()
                .eq(ProductPO::getId, id)
                .set(ProductPO::getName, entity.name())
                .set(ProductPO::getPrice, entity.price())
                .set(ProductPO::getCategory, entity.category())
                .set(ProductPO::getUpdatedAt, toSeconds(entity.updatedAt())));
        if (rows == 0) {
            return Optional.empty();
        }
        return findById(id);
    }

    @Override
    public boolean deleteById(Long id) {
        return mapper.deleteById(id) > 0;
    }

    @Override
    public boolean existsBySku(String sku) {
        return mapper.exists(new LambdaQueryWrapper<ProductPO>().eq(ProductPO::getSku, sku));
    }

    /**
     * LIKE 通配符转义。用户输入里的 % 和 _ 必须按字面处理，否则搜 "%" 会命中所有行。
     * 顺序不能反：先转义反斜杠本身，再转义 % 和 _，否则刚加上的转义符会被再次转义。
     * 依赖 MySQL 默认的反斜杠转义（未开启 NO_BACKSLASH_ESCAPES）。
     * 这不是 SQL 注入防护：参数始终以 ? 占位符传入，值不会变成 SQL 语句。
     */
    static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /**
     * 列类型是 DATETIME（无小数秒），写入前截断到秒。
     * 否则 MySQL 会把 .636 四舍五入进位到下一秒，应用里的值和库里的值就对不上。
     */
    private static LocalDateTime toSeconds(LocalDateTime time) {
        return time == null ? null : time.truncatedTo(ChronoUnit.SECONDS);
    }

    private static ProductPO toPO(ProductEntity entity) {
        ProductPO po = new ProductPO();
        po.setId(entity.id());
        po.setName(entity.name());
        po.setSku(entity.sku());
        po.setPrice(entity.price());
        po.setCategory(entity.category());
        po.setCreatedAt(toSeconds(entity.createdAt()));
        po.setUpdatedAt(toSeconds(entity.updatedAt()));
        return po;
    }

    private static ProductEntity toEntity(ProductPO po) {
        return new ProductEntity(po.getId(), po.getName(), po.getSku(), po.getPrice(),
                po.getCategory(), po.getCreatedAt(), po.getUpdatedAt());
    }
}
