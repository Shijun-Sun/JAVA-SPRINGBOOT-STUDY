package com.study.lab.flyway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Flyway 实验入口。没有 Web 依赖：启动 → Flyway 在 DataSource 就绪后自动执行迁移 → 进程退出。
 * 要观察的东西全在启动日志和 flyway_schema_history 表里。
 */
@SpringBootApplication
public class FlywayLabApplication {

    public static void main(String[] args) {
        SpringApplication.run(FlywayLabApplication.class, args);
    }
}
