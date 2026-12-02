package com.study.mall.product.service;

import com.study.mall.product.common.exception.ResourceConflictException;
import com.study.mall.product.common.exception.ResourceNotFoundException;
import com.study.mall.product.domain.dto.CreateProductRequest;
import com.study.mall.product.domain.dto.UpdateProductRequest;
import com.study.mall.product.domain.vo.ProductVO;
import com.study.mall.product.support.MysqlIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ProductService 连真实 MySQL 的集成测试：验证"内存换成数据库"之后悄悄变化的行为（M02-10 讲义第二节）。
 */
@SpringBootTest
class ProductServiceMysqlTest extends MysqlIntegrationTest {

    @Autowired
    ProductService productService;

    @Test
    @DisplayName("create 返回的 createdAt 与随后 getById 一致（DATETIME 不能把毫秒四舍五入进位）")
    void created_at_is_stable_between_create_and_get() {
        // LocalDateTime.now() 带微秒，只有一半概率小数部分 >= 0.5 秒；循环 20 次让漏网概率低于百万分之一
        for (int i = 0; i < 20; i++) {
            ProductVO created = productService.create(new CreateProductRequest("商品" + i, "SKU-" + i, new BigDecimal("1"), "手机"));
            ProductVO fetched = productService.getById(created.id());

            assertThat(fetched.createdAt()).isEqualTo(created.createdAt());
            assertThat(created.createdAt().getNano()).isZero();
        }
    }

    @Test
    @DisplayName("create 返回的价格与 getById 一致（含小数位：500 与 500.00 的区别）")
    void price_scale_is_stable_between_create_and_get() {
        ProductVO created = productService.create(new CreateProductRequest("安卓机", "SKU-1", new BigDecimal("500"), "手机"));

        assertThat(productService.getById(created.id()).price()).isEqualTo(created.price());
    }

    @Test
    @DisplayName("重复 SKU：预检查命中，409")
    void duplicate_sku_is_conflict() {
        productService.create(new CreateProductRequest("A", "SKU-1", new BigDecimal("1"), "手机"));

        assertThatThrownBy(() -> productService.create(new CreateProductRequest("B", "SKU-1", new BigDecimal("2"), "手机")))
                .isInstanceOf(ResourceConflictException.class);
    }

    @Test
    @DisplayName("并发创建同一个 SKU：恰好 1 个成功，其余都是 SKU 冲突（409），没有其它异常（500）")
    void concurrent_create_same_sku_only_one_wins() throws Exception {
        int threads = 8;
        CreateProductRequest request = new CreateProductRequest("并发商品", "SKU-RACE", new BigDecimal("9.90"), "手机");
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<ProductVO>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();                       // 所有线程就位后同时起跑，不靠 sleep 凑时间
                    return productService.create(request);
                }));
            }
            ready.await();
            go.countDown();

            int success = 0;
            int conflict = 0;
            List<Throwable> unexpected = new ArrayList<>();
            for (Future<ProductVO> future : futures) {
                try {
                    future.get();
                    success++;
                } catch (ExecutionException e) {
                    if (e.getCause() instanceof ResourceConflictException) {
                        conflict++;
                    } else {
                        unexpected.add(e.getCause());
                    }
                }
            }

            assertThat(unexpected).as("除 SKU 冲突外不应有其它异常（它们在线上会变成 500）").isEmpty();
            assertThat(success).isEqualTo(1);
            assertThat(conflict).isEqualTo(threads - 1);
            assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM product WHERE sku = 'SKU-RACE'", Integer.class)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("update：不改 SKU 和创建时间；不存在抛 404")
    void update_keeps_sku_and_created_at() {
        ProductVO created = productService.create(new CreateProductRequest("A", "SKU-1", new BigDecimal("1"), "手机"));

        ProductVO updated = productService.update(created.id(), new UpdateProductRequest("B", new BigDecimal("2.50"), "配件"));

        assertThat(updated.name()).isEqualTo("B");
        assertThat(updated.price()).isEqualTo(new BigDecimal("2.50"));
        assertThat(updated.category()).isEqualTo("配件");
        assertThat(updated.sku()).isEqualTo("SKU-1");
        assertThat(updated.createdAt()).isEqualTo(created.createdAt());
        assertThatThrownBy(() -> productService.update(999_999L, new UpdateProductRequest("B", new BigDecimal("1"), "x")))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("delete 幂等：删两次都不报错")
    void delete_is_idempotent() {
        ProductVO created = productService.create(new CreateProductRequest("A", "SKU-1", new BigDecimal("1"), "手机"));

        productService.deleteById(created.id());
        productService.deleteById(created.id());

        assertThat(productService.findById(created.id())).isEmpty();
    }
}
