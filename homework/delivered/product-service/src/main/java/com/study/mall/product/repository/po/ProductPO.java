package com.study.mall.product.repository.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * product 表的持久化对象，只在 repository 包内部使用。
 * <p>
 * 必须是带 getter/setter 的普通类：MyBatis 插入后要通过 setId 回填自增主键，
 * 且 LambdaQueryWrapper 靠 getXxx 方法名反推列名，Java record 两者都不满足（M02-10 讲义 2.1）。
 * <p>
 * 只映射业务用到的列。status、created_by、updated_by、deleted_at、version 暂不使用，
 * 依赖表上的默认值（见 V4__create_product.sql）。
 */
@TableName("product")
public class ProductPO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String sku;
    private BigDecimal price;
    private String category;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
