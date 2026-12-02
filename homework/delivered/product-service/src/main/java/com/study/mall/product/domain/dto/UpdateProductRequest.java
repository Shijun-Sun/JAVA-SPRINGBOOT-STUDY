package com.study.mall.product.domain.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 更新商品的入参 DTO。
 * SKU 不在更新范围内，不允许客户端修改。
 */
public record UpdateProductRequest(

        @NotBlank(message = "商品名称不能为空")
        @Size(min = 1, max = 100, message = "商品名称长度须在 1～100 个字符之间")
        String name,

        @NotNull(message = "价格不能为空")
        @DecimalMin(value = "0.01", message = "价格必须大于 0")
        // 对应列 DECIMAL(10,2)：整数最多 8 位、小数最多 2 位。不在入口拦住，多余小数位会被数据库静默舍入，超范围会变成 500
        @Digits(integer = 8, fraction = 2, message = "价格最多 8 位整数、2 位小数")
        BigDecimal price,

        @NotBlank(message = "分类不能为空")
        // 对应列 VARCHAR(50)，超长时数据库会报 Data too long
        @Size(max = 50, message = "分类长度不能超过 50 个字符")
        String category

) {}
