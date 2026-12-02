package com.study.mall.product.repository;

import com.study.mall.product.common.result.Page;
import com.study.mall.product.domain.entity.ProductEntity;
import com.study.mall.product.support.MysqlIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MySQL 版 Repository 集成测试，连真实的测试库（不是 H2：H2 的 LIKE、精度、唯一键行为和 MySQL 不同）。
 */
@SpringBootTest
class MybatisProductRepositoryTest extends MysqlIntegrationTest {

    @Autowired
    ProductRepository repository;

    private ProductEntity newEntity(String name, String sku, String category) {
        LocalDateTime now = LocalDateTime.of(2026, 1, 1, 10, 0, 0);
        return new ProductEntity(null, name, sku, new BigDecimal("10.00"), category, now, now);
    }

    @Test
    @DisplayName("save：自增 id 回填，返回的是库里实际存的值（价格补齐两位小数）")
    void save_generates_id_and_returns_stored_values() {
        var saved = repository.save(new ProductEntity(null, "安卓机", "SKU-1", new BigDecimal("500"), "手机",
                LocalDateTime.of(2026, 1, 1, 10, 0, 0), LocalDateTime.of(2026, 1, 1, 10, 0, 0)));

        assertThat(saved.id()).isNotNull().isPositive();
        assertThat(saved.price()).isEqualTo(new BigDecimal("500.00"));
        assertThat(repository.findById(saved.id())).contains(saved);
    }

    @Test
    @DisplayName("save：时间截断到秒而不是被数据库四舍五入进位（.999999 不能变成下一秒）")
    void save_truncates_time_to_seconds() {
        LocalDateTime almostNextSecond = LocalDateTime.of(2026, 1, 1, 10, 0, 0, 999_999_000);
        var saved = repository.save(new ProductEntity(null, "安卓机", "SKU-1", new BigDecimal("1"), "手机",
                almostNextSecond, almostNextSecond));

        assertThat(saved.createdAt()).isEqualTo(LocalDateTime.of(2026, 1, 1, 10, 0, 0));
        assertThat(repository.findById(saved.id()).orElseThrow().createdAt()).isEqualTo(saved.createdAt());
    }

    @Test
    @DisplayName("save：sku 唯一键冲突抛 DuplicateKeyException")
    void save_duplicate_sku_throws() {
        repository.save(newEntity("A", "SKU-1", "手机"));

        assertThatThrownBy(() -> repository.save(newEntity("B", "SKU-1", "手机")))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    @DisplayName("existsBySku")
    void exists_by_sku() {
        repository.save(newEntity("A", "SKU-1", "手机"));

        assertThat(repository.existsBySku("SKU-1")).isTrue();
        assertThat(repository.existsBySku("SKU-2")).isFalse();
    }

    @Test
    @DisplayName("update：只改名称/价格/分类/更新时间，sku 与创建时间不变；id 不存在返回 empty")
    void update_changes_only_editable_fields() {
        var saved = repository.save(newEntity("A", "SKU-1", "手机"));
        LocalDateTime later = LocalDateTime.of(2026, 2, 2, 12, 30, 45);

        var updated = repository.update(saved.id(), new ProductEntity(saved.id(), "B", "IGNORED-SKU",
                new BigDecimal("99.90"), "配件", LocalDateTime.of(2000, 1, 1, 0, 0), later)).orElseThrow();

        assertThat(updated.name()).isEqualTo("B");
        assertThat(updated.price()).isEqualTo(new BigDecimal("99.90"));
        assertThat(updated.category()).isEqualTo("配件");
        assertThat(updated.updatedAt()).isEqualTo(later);
        assertThat(updated.sku()).isEqualTo("SKU-1");
        assertThat(updated.createdAt()).isEqualTo(saved.createdAt());
        assertThat(repository.update(999_999L, saved)).isEmpty();
    }

    @Test
    @DisplayName("deleteById：存在返回 true，再删返回 false")
    void delete_by_id() {
        var saved = repository.save(newEntity("A", "SKU-1", "手机"));

        assertThat(repository.deleteById(saved.id())).isTrue();
        assertThat(repository.deleteById(saved.id())).isFalse();
        assertThat(repository.findById(saved.id())).isEmpty();
    }

    @Test
    @DisplayName("findPage：空表返回空页，total 与 totalPages 为 0")
    void find_page_empty_table() {
        Page<ProductEntity> page = repository.findPage(null, 0, 20);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isZero();
        assertThat(page.totalPages()).isZero();
    }

    @Test
    @DisplayName("findPage：按 id 升序分页，末页不满，越界页为空；超大页码不溢出")
    void find_page_boundaries() {
        for (int i = 1; i <= 5; i++) {
            repository.save(newEntity("商品" + i, "SKU-" + i, "手机"));
        }

        Page<ProductEntity> first = repository.findPage(null, 0, 2);
        Page<ProductEntity> last = repository.findPage(null, 2, 2);
        Page<ProductEntity> beyond = repository.findPage(null, 3, 2);
        Page<ProductEntity> huge = repository.findPage(null, Integer.MAX_VALUE, 20);

        assertThat(first.items()).extracting(ProductEntity::name).containsExactly("商品1", "商品2");
        assertThat(first.total()).isEqualTo(5);
        assertThat(first.totalPages()).isEqualTo(3);
        assertThat(last.items()).extracting(ProductEntity::name).containsExactly("商品5");
        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.total()).isEqualTo(5);
        assertThat(huge.items()).isEmpty();
        assertThat(huge.total()).isEqualTo(5);
    }

    @Test
    @DisplayName("findPage keyword：匹配名称或分类，空白关键字不过滤")
    void find_page_keyword_matches_name_or_category() {
        repository.save(newEntity("iPhone 15", "SKU-1", "手机"));
        repository.save(newEntity("充电线", "SKU-2", "配件"));
        repository.save(newEntity("保护壳", "SKU-3", "手机配件"));

        assertThat(names(repository.findPage("iphone", 0, 20))).containsExactly("iPhone 15");
        assertThat(names(repository.findPage("手机", 0, 20))).containsExactly("iPhone 15", "保护壳");
        assertThat(repository.findPage("   ", 0, 20).total()).isEqualTo(3);
        assertThat(repository.findPage("", 0, 20).total()).isEqualTo(3);
    }

    @Test
    @DisplayName("findPage keyword：% 和 _ 按字面匹配，不是通配符")
    void find_page_keyword_wildcards_are_literal() {
        repository.save(newEntity("a_b", "SKU-1", "x"));
        repository.save(newEntity("axb", "SKU-2", "x"));
        repository.save(newEntity("100%", "SKU-3", "x"));
        repository.save(newEntity("100 percent", "SKU-4", "x"));
        repository.save(newEntity("C:\\dir", "SKU-5", "x"));

        // 未转义时 a_b 会同时命中 axb，% 会命中所有行
        assertThat(names(repository.findPage("a_b", 0, 20))).containsExactly("a_b");
        assertThat(names(repository.findPage("%", 0, 20))).containsExactly("100%");
        assertThat(names(repository.findPage("_", 0, 20))).containsExactly("a_b");
        assertThat(names(repository.findPage("\\", 0, 20))).containsExactly("C:\\dir");
        assertThat(names(repository.findPage("100%", 0, 20))).containsExactly("100%");
    }

    @Test
    @DisplayName("escapeLike：先转义反斜杠，再转义 % 和 _")
    void escape_like_order() {
        assertThat(MybatisProductRepository.escapeLike("a_b%c\\d")).isEqualTo("a\\_b\\%c\\\\d");
        assertThat(MybatisProductRepository.escapeLike("plain")).isEqualTo("plain");
    }

    private static List<String> names(Page<ProductEntity> page) {
        return page.items().stream().map(ProductEntity::name).toList();
    }
}
