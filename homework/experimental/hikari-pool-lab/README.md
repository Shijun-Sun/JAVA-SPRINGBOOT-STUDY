# HikariCP 连接池实验 · 实验脚手架（hikari-pool-lab）

> **性质**：知识点实验 / 机制观察（`homework/experimental/`），**不属于正式交付**，不阻塞任何模块推进。
> **目标**：把 M02 第 07 章的连接池理论在**真实 MySQL** 上"跑起来、看出来、压出来"——
> 用 Actuator 看连接池指标，亲手复现"池耗尽 + 排队 + `connectionTimeout` 超时"，观察 `maxLifetime`、泄漏检测。
> **配套讲解**：[理论学习 · M02-07 · 连接池 HikariCP](../../../理论学习/M02-MySQL与持久层/07-连接池HikariCP/学习/07-连接池HikariCP.md)
> **配套作业**：[作业 07 · 连接池 HikariCP 实战](../../../理论学习/M02-MySQL与持久层/07-连接池HikariCP/作业/07-连接池HikariCP实战.md)

这是一个**最小可运行**的 Spring Boot 工程：Web + JDBC（自带 HikariCP）+ Actuator，连到 M02 的 `mysql84`。
你在这里怎么改 `application.yml` 都行，改坏了 `git checkout` 还原即可。

---

## 一、技术栈与结构

| 项 | 值 |
|----|----|
| Spring Boot | 4.1.0（HikariCP 为默认连接池，随 `spring-boot-starter-jdbc` 引入） |
| Java | 21（目标版本；本机 JDK 更高也能跑） |
| 端口 | `8081`（避开 `product-service` 的 8080） |
| 依赖库 | `mysql84` 容器 / 库 `mall`（只用 `SELECT 1` / `SELECT SLEEP()`，不依赖业务表） |

```
hikari-pool-lab/
├── pom.xml
├── src/main/java/com/study/lab/hikari/
│   ├── HikariPoolLabApplication.java   # 启动类
│   └── PoolDemoController.java         # /ping 连通性自检、/slow 占住连接制造池耗尽
└── src/main/resources/application.yml  # 连接池参数（实验起点：故意把池设小）
```

---

## 二、启动

```bash
# 1) 确认 MySQL 在（没有就按 sql-practice-lab/README.md 末尾重建）
docker ps --filter name=mysql84

# 2) 启动（首次下依赖稍等，看到 Started HikariPoolLabApplication 即就绪）
cd homework/experimental/hikari-pool-lab
mvn spring-boot:run

# 3) 冒烟自检
curl -s http://localhost:8081/ping             # 期望 {"db":"up",...}
curl -s http://localhost:8081/actuator/health  # 期望 status=UP、db=UP
```

---

## 三、两个端点

| 端点 | 说明 |
|------|------|
| `GET /ping` | 借一条连接跑 `SELECT 1` 立刻归还，确认连上了 MySQL |
| `GET /slow?seconds=N` | 借一条连接跑 `SELECT SLEEP(N)`，把连接占住 N 秒（0～30）再还——模拟慢 SQL / 长事务占连接 |

---

## 四、看连接池指标（Actuator）

```bash
for m in connections connections.active connections.idle connections.pending connections.timeout; do
  printf "%-28s " "hikaricp.$m"
  curl -s "http://localhost:8081/actuator/metrics/hikaricp.$m" \
    | python3 -c "import sys,json;print(json.load(sys.stdin)['measurements'][0]['value'])"
done
```

| 指标 | 含义 |
|------|------|
| `hikaricp.connections` | 池里总连接数 |
| `hikaricp.connections.active` | 正在被使用的连接数 |
| `hikaricp.connections.idle` | 空闲连接数 |
| `hikaricp.connections.pending` | **正在排队等连接的线程数**（>0 = 池不够 / 被占满） |
| `hikaricp.connections.timeout` | 借连接超时的累计次数 |

---

## 五、核心实验：复现池耗尽 + 超时

脚手架默认 `maximum-pool-size: 2`、`connection-timeout: 5000`。并发发 4 个各占 8 秒的 `/slow`：

```bash
for i in 1 2 3 4; do
  ( curl -s -w "req$i -> HTTP %{http_code} in %{time_total}s\n" -o /dev/null \
      "http://localhost:8081/slow?seconds=8" & )
done
```

预期：2 个请求拿到连接（约 8s 后 `HTTP 200`），另 2 个排队等约 5s 后 `connection-timeout` 超时（`HTTP 500`），`hikaricp.connections.timeout` +2。发出后 2~3 秒内查指标能看到 `active=2`、`pending=2`。

> 详细任务步骤、验收标准、分析题见[作业 07](../../../理论学习/M02-MySQL与持久层/07-连接池HikariCP/作业/07-连接池HikariCP实战.md)。

---

## 六、application.yml 里的可调参数（实验对象）

起点故意把池设小，方便快速看到排队和超时。任务会让你改这些值对比：

| 参数 | 起点值 | 实验中怎么动 |
|------|--------|-------------|
| `maximum-pool-size` / `minimum-idle` | `2` / `2` | 任务三调到 5 对比是否还超时 |
| `connection-timeout` | `5000` | 借不到连接等多久（调小=快速看到超时） |
| `max-lifetime` | `1740000` | 讲义要求比 DB `wait_timeout` 短几秒 |
| `leak-detection-threshold` | 注释（=0 关闭） | 任务五打开成 `2000` 观察泄漏告警 |

> 改完 `application.yml` 要**重启** `mvn spring-boot:run` 才生效。做完实验把参数改回起点值。

---

## 七、答案政策

按仓库教学规则，本实验默认**只给可运行环境 + 任务 + 验收方式，不直接给"改造后的标准配置/分析答案"**。

- 想让我**批改**你的观察记录 / 参数取值 / 分析：贴上你的记录，说 `Review 作业 07`，我按"结论 / 错误 / 改进方向 / 架构视角"反馈，默认不直接给答案。
- 想**直接要参考答案**：明确说 `直接给标准答案 作业07-任务N`，我再给（你主动触发的例外）。

> 观察记录建议放 `observations/`（自建目录）。实验代码留还是删由你决定。
