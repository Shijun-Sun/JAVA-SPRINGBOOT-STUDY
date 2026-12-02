package com.study.mall.product.repository;

import com.study.mall.product.common.result.Page;
import com.study.mall.product.domain.entity.ProductEntity;

import java.util.Optional;

/**
 * 商品存储抽象。Service 只依赖本接口，具体存储（内存、MySQL）可以替换而不影响业务层。
 */
public interface ProductRepository {

    /**
     * 保存新商品，由存储生成 id，忽略入参的 id 字段，返回带 id 的实体。
     */
    ProductEntity save(ProductEntity entity);

    Optional<ProductEntity> findById(Long id);

    /**
     * 分页 + 关键字过滤，按 id 升序。
     *
     * @param keyword 按名称或分类包含匹配，null 或空白表示不过滤；其中的 % 和 _ 按字面处理
     * @param page    页码，从 0 开始
     * @param size    每页大小，调用方保证已按配置上限截断
     */
    Page<ProductEntity> findPage(String keyword, int page, int size);

    /**
     * 整体替换，id 不存在时返回 empty。
     */
    Optional<ProductEntity> update(Long id, ProductEntity entity);

    /**
     * 删除商品，存在并成功删除返回 true，不存在返回 false。
     */
    boolean deleteById(Long id);

    boolean existsBySku(String sku);
}
