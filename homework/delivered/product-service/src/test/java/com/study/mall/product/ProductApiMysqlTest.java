package com.study.mall.product;

import com.study.mall.product.support.MysqlIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 端到端（Controller → Service → MyBatis → MySQL）验证：对外接口与错误契约在换成数据库之后保持不变。
 */
@SpringBootTest
@AutoConfigureMockMvc
class ProductApiMysqlTest extends MysqlIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    private static String body(String name, String sku, String price, String category) {
        return "{\"name\":\"" + name + "\",\"sku\":\"" + sku + "\",\"price\":" + price + ",\"category\":\"" + category + "\"}";
    }

    private MvcResult create(String name, String sku, String price, String category) throws Exception {
        return mockMvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                .content(body(name, sku, price, category))).andReturn();
    }

    @Test
    @DisplayName("POST 返回的内容与随后 GET 完全一致（createdAt、price 的 JSON 文本都相同）")
    void post_and_get_return_identical_data() throws Exception {
        MvcResult created = create("安卓机", "SKU-1", "500", "手机");
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        String postJson = created.getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(postJson, "$.data.id").toString();

        MvcResult fetched = mockMvc.perform(get("/api/v1/products/{id}", id)).andExpect(status().isOk()).andReturn();

        assertThat(fetched.getResponse().getContentAsString()).isEqualTo(postJson);
    }

    @Test
    @DisplayName("重复 SKU：409 + PRODUCT_SKU_CONFLICT")
    void duplicate_sku_returns_409() throws Exception {
        create("A", "SKU-1", "1", "手机");

        mockMvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content(body("B", "SKU-1", "2", "手机")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SKU_CONFLICT"));
    }

    @Test
    @DisplayName("列表：按 id 升序分页，page 从 0 开始，size 超过上限时静默截断到 max-size")
    void list_paging_contract() throws Exception {
        for (int i = 1; i <= 3; i++) {
            create("商品" + i, "SKU-" + i, "10", "手机");
        }

        mockMvc.perform(get("/api/v1/products").param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].name").value("商品1"))
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2));
        mockMvc.perform(get("/api/v1/products").param("page", "1").param("size", "2"))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].name").value("商品3"));
        // 测试配置 product.pagination.max-size = 100
        mockMvc.perform(get("/api/v1/products").param("size", "1000"))
                .andExpect(jsonPath("$.data.size").value(100));
    }

    @Test
    @DisplayName("列表 keyword：% 按字面匹配，不会命中全部商品")
    void list_keyword_percent_is_literal() throws Exception {
        create("普通商品", "SKU-1", "10", "手机");
        create("100% 纯棉", "SKU-2", "10", "服饰");

        mockMvc.perform(get("/api/v1/products").param("keyword", "%"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].name").value("100% 纯棉"));
    }

    @Test
    @DisplayName("PUT：更新成功保持 SKU 与创建时间；不存在 404；DELETE 幂等 204")
    void update_and_delete_contract() throws Exception {
        MvcResult created = create("A", "SKU-1", "1", "手机");
        String id = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.data.id").toString();
        String createdAt = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.data.createdAt");

        mockMvc.perform(put("/api/v1/products/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"B\",\"price\":2.5,\"category\":\"配件\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("B"))
                .andExpect(jsonPath("$.data.sku").value("SKU-1"))
                .andExpect(jsonPath("$.data.createdAt").value(createdAt));
        mockMvc.perform(put("/api/v1/products/{id}", 999999).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"B\",\"price\":2.5,\"category\":\"配件\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        mockMvc.perform(delete("/api/v1/products/{id}", id)).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/products/{id}", id)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/products/{id}", id)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("非法价格（多余小数位 / 超出 DECIMAL(10,2) 范围）和超长分类：端到端 400，不是 200 或 500")
    void invalid_values_return_400_end_to_end() throws Exception {
        for (String json : new String[]{
                body("A", "SKU-1", "19.999", "手机"),
                body("A", "SKU-1", "99999999999", "手机"),
                body("A", "SKU-1", "1", "类".repeat(51))}) {
            mockMvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM product", Integer.class)).isZero();
    }
}
