package com.study.mall.product.service;

import com.study.mall.product.common.exception.ResourceConflictException;
import com.study.mall.product.common.exception.ResourceNotFoundException;
import com.study.mall.product.common.result.Page;
import com.study.mall.product.config.ProductConfig;
import com.study.mall.product.domain.dto.CreateProductRequest;
import com.study.mall.product.domain.dto.ProductQuery;
import com.study.mall.product.domain.dto.UpdateProductRequest;
import com.study.mall.product.domain.entity.ProductEntity;
import com.study.mall.product.domain.vo.ProductSummaryVO;
import com.study.mall.product.domain.vo.ProductVO;
import com.study.mall.product.repository.ProductRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class ProductService {

    private final ProductRepository repository;
    private final ProductConfig productConfig;

    public ProductService(ProductRepository repository, ProductConfig productConfig) {
        this.repository = repository;
        this.productConfig = productConfig;
    }

    /**
     * 创建商品。SKU 已存在时抛 ResourceConflictException（409）。
     * 先查一次是为了给出更早的友好提示，但它不是正确性保证：并发下两个请求可能同时通过检查，
     * 最终由数据库的 uk_sku 唯一索引裁决，冲突时捕获 DuplicateKeyException 转成同样的 409。
     */
    @Transactional
    public ProductVO create(CreateProductRequest request) {
        if (repository.existsBySku(request.sku())) {
            throw new ResourceConflictException(request.sku());
        }
        LocalDateTime now = LocalDateTime.now();
        ProductEntity entity = new ProductEntity(
                null,
                request.name(),
                request.sku(),
                request.price(),
                request.category(),
                now,
                now
        );
        try {
            return toVO(repository.save(entity));
        } catch (DuplicateKeyException e) {
            throw new ResourceConflictException(request.sku());
        }
    }

    @Transactional(readOnly = true)
    public Optional<ProductVO> findById(Long id) {
        return repository.findById(id).map(this::toVO);
    }

    @Transactional(readOnly = true)
    public ProductVO getById(Long id) {
        return findById(id).orElseThrow(() -> new ResourceNotFoundException(id, "商品"));
    }

    /**
     * 分页 + 关键字过滤查询，对外列表接口使用。
     * 过滤和分页都在数据库里完成（LIMIT），keyword 按名称或分类包含匹配。
     * 请求的 size 超过配置上限 product.pagination.max-size 时静默截断，不报错。
     */
    @Transactional(readOnly = true)
    public Page<ProductSummaryVO> list(ProductQuery query) {
        int maxSize = productConfig.pagination().maxSize();
        int size = Math.min(query.size(), maxSize);
        int page = query.page();
        Page<ProductEntity> result = repository.findPage(query.keyword(), page, size);
        List<ProductSummaryVO> items = result.items().stream()
                .map(this::toSummaryVO)
                .toList();
        return Page.of(items, result.total(), page, size);
    }

    /**
     * 更新商品。id 不存在时抛 ResourceNotFoundException。
     * 注意：这是"读—改—写"，并发更新同一商品时后写覆盖先写（未启用乐观锁，见 MybatisPlusConfig）。
     */
    @Transactional
    public ProductVO update(Long id, UpdateProductRequest request) {
        ProductEntity existing = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(id, "商品"));

        LocalDateTime now = LocalDateTime.now();
        ProductEntity updated = new ProductEntity(
                id,
                request.name(),
                existing.sku(),         // SKU 不允许修改
                request.price(),
                request.category(),
                existing.createdAt(),   // 创建时间保持不变
                now
        );
        // 读到之后、更新之前商品可能被并发删除，此时同样按"不存在"处理，而不是 500
        return toVO(repository.update(id, updated).orElseThrow(() -> new ResourceNotFoundException(id, "商品")));
    }

    /**
     * 删除商品，幂等，不存在时静默返回。
     */
    @Transactional
    public void deleteById(Long id) {
        repository.deleteById(id);
    }

    // ---- 私有转换方法 ----

    private ProductVO toVO(ProductEntity entity) {
        return new ProductVO(
                entity.id(),
                entity.name(),
                entity.sku(),
                entity.price(),
                entity.category(),
                entity.createdAt()
        );
    }

    private ProductSummaryVO toSummaryVO(ProductEntity entity) {
        return new ProductSummaryVO(
                entity.id(),
                entity.name(),
                entity.price(),
                entity.category(),
                entity.createdAt()
        );
    }
}
