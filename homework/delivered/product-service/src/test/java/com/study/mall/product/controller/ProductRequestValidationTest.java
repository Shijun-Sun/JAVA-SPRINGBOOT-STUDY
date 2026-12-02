package com.study.mall.product.controller;

import com.study.mall.product.service.ProductService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.stream.Stream;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 入参校验必须覆盖数据库列约束：price DECIMAL(10,2)、category VARCHAR(50)。
 * 校验放在入口返回 400，否则多余小数位会被数据库静默舍入，超范围会变成 500。
 * 单独成类，不改动原有的 ProductControllerTest。
 */
@WebMvcTest(ProductController.class)
class ProductRequestValidationTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ProductService productService;

    static Stream<Arguments> invalidPriceAndCategory() {
        return Stream.of(
                Arguments.of("价格 3 位小数", "19.999", "手机", "price"),
                Arguments.of("价格整数超过 8 位", "123456789", "手机", "price"),
                Arguments.of("价格超出 DECIMAL(10,2) 范围", "99999999999", "手机", "price"),
                Arguments.of("价格科学计数法超范围", "1E+10", "手机", "price"),
                Arguments.of("分类 51 个字符", "10", "类".repeat(51), "category")
        );
    }

    @ParameterizedTest(name = "POST {0} → 400")
    @MethodSource("invalidPriceAndCategory")
    @DisplayName("POST 非法价格/分类：400 且指出字段")
    void create_rejects_values_the_database_cannot_hold(String ignored, String price, String category, String field) throws Exception {
        String json = "{\"name\":\"A\",\"sku\":\"SKU-1\",\"price\":" + price + ",\"category\":\"" + category + "\"}";

        mockMvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.data." + field).exists());
    }

    @ParameterizedTest(name = "PUT {0} → 400")
    @MethodSource("invalidPriceAndCategory")
    @DisplayName("PUT 非法价格/分类：400 且指出字段")
    void update_rejects_values_the_database_cannot_hold(String ignored, String price, String category, String field) throws Exception {
        String json = "{\"name\":\"A\",\"price\":" + price + ",\"category\":\"" + category + "\"}";

        mockMvc.perform(put("/api/v1/products/{id}", 1).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.data." + field).exists());
    }

    @ParameterizedTest(name = "边界合法值 {0} 不被拦截")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"0.01", "99999999.99", "10", "19.9"})
    @DisplayName("POST 边界合法价格：不是 400")
    void create_accepts_boundary_prices(String price) throws Exception {
        String json = "{\"name\":\"A\",\"sku\":\"SKU-1\",\"price\":" + price + ",\"category\":\"" + "类".repeat(50) + "\"}";

        mockMvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated());
    }
}
