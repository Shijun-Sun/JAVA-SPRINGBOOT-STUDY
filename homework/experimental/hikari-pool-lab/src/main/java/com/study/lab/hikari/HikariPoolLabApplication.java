package com.study.lab.hikari;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * HikariCP 连接池观察实验的启动类。
 * 目的：把连接池"跑起来、看出来、压出来"，不属于正式交付。
 */
@SpringBootApplication
public class HikariPoolLabApplication {

    public static void main(String[] args) {
        SpringApplication.run(HikariPoolLabApplication.class, args);
    }
}
