package com.study.lab.hikari;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 用来"触发借连接"的最小端点，配合 Actuator 的 hikaricp.* 指标观察连接池行为。
 *
 * <p>核心实验思路：把 maximum-pool-size 调小（如 2），再并发打 /slow，
 * 让在用连接数顶到上限，多出来的请求就会排队等 connection-timeout，最终超时报错——
 * 亲手复现讲义第二、五节说的"池满排队 + connectionTimeout"。</p>
 */
@RestController
public class PoolDemoController {

    private final JdbcTemplate jdbcTemplate;

    public PoolDemoController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 连通性自检：借一条连接执行 SELECT 1，立刻归还。用来确认 lab 连上了 mysql84。 */
    @GetMapping("/ping")
    public Map<String, Object> ping() {
        Integer one = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("db", one != null ? "up" : "unknown");
        body.put("thread", Thread.currentThread().getName());
        return body;
    }

    /**
     * 慢查询：借一条连接执行 SELECT SLEEP(seconds)，把连接占住 seconds 秒再归还。
     * 并发调用它、且并发数 > maximum-pool-size 时，多出来的请求会在连接池里排队。
     *
     * @param seconds 占用连接的秒数，默认 3，最大 30（防手滑占太久）
     */
    @GetMapping("/slow")
    public Map<String, Object> slow(@RequestParam(defaultValue = "3") int seconds) {
        int hold = Math.min(Math.max(seconds, 0), 30);
        Instant start = Instant.now();
        // SLEEP 在数据库侧阻塞，这段时间连接一直被本请求占着，模拟"慢 SQL / 长事务占连接"
        jdbcTemplate.queryForObject("SELECT SLEEP(?)", Integer.class, hold);
        long waitedMs = Duration.between(start, Instant.now()).toMillis();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("heldSeconds", hold);
        body.put("elapsedMs", waitedMs);
        body.put("thread", Thread.currentThread().getName());
        return body;
    }
}
