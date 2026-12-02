package com.study.mall.product.service;


import com.study.mall.product.common.exception.ResourceConflictException;
import com.study.mall.product.common.exception.ResourceNotFoundException;
import com.study.mall.product.common.result.Page;
import com.study.mall.product.config.ProductConfig;
import com.study.mall.product.domain.dto.CreateProductRequest;
import com.study.mall.product.domain.dto.ProductQuery;
import com.study.mall.product.domain.entity.ProductEntity;
import com.study.mall.product.domain.vo.ProductSummaryVO;
import com.study.mall.product.repository.ProductRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {
    @Mock
    ProductRepository productRepository;

    @Mock
    ProductConfig productConfig;

    @InjectMocks
    ProductService productService;

    @Test
    @DisplayName("创建商品时SKU已存在")
    void creat_product_when_sku_exist() {
       // 打桩，相当于自己new ProductRepository 写好前置条件
       when(productRepository.existsBySku("SKU-1")).thenReturn(true);

       var request = new CreateProductRequest("安卓机", "SKU-1", new BigDecimal("500"), "手机");

        assertThatThrownBy(() -> productService.create(request)).isInstanceOf(ResourceConflictException.class).hasMessageContaining("SKU 已存在");

        verify(productRepository, never()).save(any());
    }

    @Test
    @DisplayName("创建商品时SKU不存在，正常保存")
    void creat_product_when_sku_not_exist() {
        // 打桩，相当于自己new ProductRepository 写好前置条件
        when(productRepository.existsBySku("SKU-1")).thenReturn(false);


        // 让 save 原样返回传入的实体(常用手法)
        when(productRepository.save(any(ProductEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var request = new CreateProductRequest("安卓机", "SKU-1", new BigDecimal("500"), "手机");

        var vo = productService.create(request);
        assertThat(vo.sku()).isEqualTo("SKU-1");
        verify(productRepository).save(any(ProductEntity.class));
    }

    @Test
    @DisplayName("getById：id 不存在时抛 ResourceNotFoundException")
    void get_by_id_when_not_found() {
        when(productRepository.findById(99L)).thenReturn(java.util.Optional.empty());

        assertThatThrownBy(() -> productService.getById(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("不存在");
    }

    @Test
    @DisplayName("list：请求 size 超过配置上限时被截断到上限")
    void list_size_truncated_to_max() {
        // 上限设为 2，请求 size=10，期望传给存储层的 size 是 2，返回不超过 2 条
        when(productConfig.pagination()).thenReturn(new ProductConfig.Pagination(2));
        LocalDateTime now = LocalDateTime.now();
        List<ProductEntity> firstPage = List.of(
                new ProductEntity(1L, "商品1", "SKU-1", new BigDecimal("10"), "手机", now, now),
                new ProductEntity(2L, "商品2", "SKU-2", new BigDecimal("20"), "手机", now, now)
        );
        // 存储层按 (page=0, size=2) 返回首页 2 条，总数 5 条
        when(productRepository.findPage(null, 0, 2)).thenReturn(Page.of(firstPage, 5, 0, 2));
        Page<ProductSummaryVO> page = productService.list(new ProductQuery(0, 10, null));
        // size 被截断到上限 2，首页只返回 2 条，但 total 仍为全部 5 条
        assertThat(page.size()).isEqualTo(2);
        assertThat(page.items()).hasSize(2);
        assertThat(page.total()).isEqualTo(5);
        // 证明截断发生在 Service：传给存储层的是 2，而不是请求里的 10
        verify(productRepository).findPage(null, 0, 2);
    }
    @Test
    @DisplayName("创建商品：预检查通过但并发下被唯一索引拦截，转成 SKU 冲突而不是 500")
    void create_product_when_unique_key_violated_concurrently() {
        // 模拟两个请求同时通过了 existsBySku，后到的那个在 insert 时撞上 uk_sku
        when(productRepository.existsBySku("SKU-1")).thenReturn(false);
        when(productRepository.save(any(ProductEntity.class)))
                .thenThrow(new org.springframework.dao.DuplicateKeyException("uk_sku"));
        var request = new CreateProductRequest("安卓机", "SKU-1", new BigDecimal("500"), "手机");
        assertThatThrownBy(() -> productService.create(request))
                .isInstanceOf(ResourceConflictException.class)
                .hasMessageContaining("SKU 已存在");
    }
    @Test
    @DisplayName("deleteById：委托 repository.deleteById 执行删除")
    void delete_by_id_delegates_to_repository() {
        productService.deleteById(7L);

        verify(productRepository).deleteById(7L);
    }

}
