package com.study.mall.product.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 需要真实 MySQL 的集成测试基类，负责数据隔离。
 * <p>
 * 策略：每个测试前清空 product 表。代价是测试之间不能并行，且依赖本机 mysql84 容器在运行；
 * 好处是实现简单、测试之间互不污染，也允许测试里有多线程提交（事务回滚方案做不到这一点）。
 * <p>
 * 安全阀：清表前先确认连的是专用测试库，绝不允许对 mall 开发库执行 DELETE。
 */
public abstract class MysqlIntegrationTest {

    protected static final String TEST_DATABASE = "mall_product_test";

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanProductTable() {
        String current = jdbcTemplate.queryForObject("SELECT DATABASE()", String.class);
        if (!TEST_DATABASE.equals(current)) {
            throw new IllegalStateException("拒绝清表：测试只允许连接 " + TEST_DATABASE + "，当前连接的是 " + current);
        }
        jdbcTemplate.update("DELETE FROM product");
    }
}
