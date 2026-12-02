package com.study.lab.persistence;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 持久层集成实验启动类。
 * @MapperScan 告诉 MyBatis-Plus 去哪个包扫描 Mapper 接口，否则注入不到。
 */
@SpringBootApplication
@MapperScan("com.study.lab.persistence.mapper")
public class PersistenceLabApplication {

    public static void main(String[] args) {
        SpringApplication.run(PersistenceLabApplication.class, args);
    }
}
