# M02-07 · 连接池 HikariCP：原理与参数调优

> **预计阅读时间**：90～120 分钟（比 05/06 轻，但"池不是越大越好"这一点要真想通）
> **配套作业**：[作业 07 · 连接池 HikariCP 实战](../作业/07-连接池HikariCP实战.md)
> **版本基线**：Spring Boot 4.1.0（默认连接池即 HikariCP）、MySQL 8.4、JDBC 驱动 `mysql-connector-j`
> **前置**：[M02-05 · 事务与 MVCC](../../05-事务隔离级别与MVCC/学习/05-事务隔离级别与MVCC.md)、[M02-06 · 锁与死锁排查](../../06-锁-行锁间隙锁与死锁排查/学习/06-锁-行锁间隙锁与死锁排查.md)（长事务持锁又占连接，本章把"连接"这一维补上）

> **本章目标**
> - 说清一个数据库连接到底"贵"在哪，为什么每次现建现关扛不住高并发
> - 讲清连接池的核心机制：预建、复用、借还、等待队列、超时与回收
> - 知道 HikariCP 为什么是 Spring Boot 的默认池、它"快"在哪（不神化，抓住几个关键设计）
> - 记住 HikariCP 的核心参数**及经官方核实的默认值**，能解释每个参数在调什么
> - 真正想通**"连接池不是越大越好"**——会用池大小公式，能解释为什么小池反而更快
> - 会用 Actuator + Micrometer 把连接池的活跃/空闲/等待指标**看出来**
> - 避开几个线上高频坑：`maxLifetime` 撞上 DB 侧 `wait_timeout`、连接泄漏、池开太大压垮 DB

---

## 一、我们在解决什么问题：一个数据库连接有多贵

前面 01~06 章都在"裸 SQL 层"练，用的是命令行或图形客户端连 MySQL。但真到 `product-service` 里，每来一个 HTTP 请求都要执行 SQL，问题就来了：**每处理一个请求就现开一个数据库连接、用完就关，行不行？**

先看"开一个连接"到底做了多少事：

1. 应用向 MySQL 发起 TCP 三次握手（网络往返）；
2. MySQL 做**认证握手**：交换能力标志、传密码盐、校验账号密码、分配权限上下文；
3. 服务端为这条连接**分配线程/内存**（连接缓冲、会话变量、事务上下文等）；
4. 用完关闭时又要 TCP 四次挥手 + 服务端回收资源。

这一套下来，**建连接的耗时常常和一条简单查询本身相当、甚至更贵**（尤其跨网络、要 TLS 时更明显）。高并发下每请求现建现关，等于把大量 CPU 和网络花在"握手/认证/回收"上，真正干活的查询反而被挤。而且 MySQL 的最大连接数（`max_connections`，默认 151）有限，连接疯狂创建还会**打满服务端连接数直接拒绝服务**。

> 类比：连接就像"打电话"。每次要数据就重新拨号、通话一句、马上挂断，再要再拨——拨号（握手认证）的开销远大于说的那句话。**连接池就是"把电话线一直占着复用"**：一批线路建好放在那儿，谁要用就借一条，用完还回去，不真正挂断。

这就是连接池要解决的问题：**用"预先建好、循环复用"的一小批长连接，摊掉建连接的高昂固定成本，同时给数据库的并发连接数封一个上限。**

---

## 二、连接池的核心机制 ⭐

不管哪家连接池（HikariCP、Druid、DBCP2、C3P0……），核心就这几件事：

### 2.1 预建 + 复用

启动时（或首次使用时）先建好一批物理连接放进池里。业务要用时**借（borrow / getConnection）**一条，用完**还（return / close）**回池——注意：**你在代码里调用的 `connection.close()`，对池化连接不是真关闭，而是"归还到池"**。物理 TCP 连接一直留着复用。

```java
// 表面在"关连接"，实际是把连接还回池里，物理连接不断开
try (Connection conn = dataSource.getConnection()) {   // 借
    // ... 执行 SQL ...
}                                                        // try-with-resources 自动 close = 还回池
```

### 2.2 借还与等待队列 ⭐

池里连接是有限的（`maximumPoolSize`）。并发请求超过池容量时会发生什么：

- 有空闲连接 → 立刻借出；
- 没有空闲、且池未达上限 → 视配置新建一条（HikariCP 默认是固定大小池，见第四节）；
- 没有空闲、且池已满 → **调用方阻塞排队**，最多等 `connectionTimeout`（默认 30 秒）；等到有人归还就拿到，超时还没等到就抛 `SQLTransientConnectionException: ... Connection is not available, request timed out`。

**这条"排队 + 超时"逻辑是连接池的灵魂**：它把"数据库能同时处理多少并发"这件事，从"无限地开连接"变成"一个可控的小池 + 应用线程排队"。第五节会讲，这恰恰是性能更好的原因。

### 2.3 连接的健康与回收

长连接放久了会出问题：数据库可能主动踢掉空闲太久的连接、网络设备可能悄悄断开。连接池要保证**借出去的连接是活的**：

- **存活检测**：借出前（或定期 keepalive）用 JDBC4 的 `Connection.isValid()` ping 一下，坏的丢弃重建；
- **最大存活时间**（`maxLifetime`）：连接用满一定时长就主动退休重建，避免"太老"的连接积累问题；
- **空闲回收**（`idleTimeout`）：空闲太久的多余连接关掉，把池缩回最小空闲数（仅当允许池伸缩时）。

---

## 三、HikariCP 为什么是默认、"快"在哪 ⭐

Spring Boot 2.0 起把 HikariCP 定为**默认连接池**（引入 `spring-boot-starter-jdbc` / `-data-jpa` 就自带，无需额外依赖）。它的卖点是"快而轻"。不用神化，抓住几个能说清的设计：

| 设计 | 在干什么 | 带来的好处 |
|------|---------|-----------|
| **字节码极简** | 用字节码工具把代理/委托类裁到很小，减少方法调用层级 | JIT 更容易内联，借还路径短 |
| **`ConcurrentBag`** | 自定义的无锁并发容器管理连接，尽量让线程拿到"自己上次用过"的连接 | 减少线程间锁竞争，借还快 |
| **`FastList`** | 用去掉边界检查的轻量 List 替代 `ArrayList` 存 `Statement`/`ResultSet` | 关闭连接时清理更快 |
| **不做多余的事** | 不默认跑心跳线程狂测连接、配置项克制 | 开销小、行为可预测 |

> 对我们现阶段：**记住"它默认、够快、配置简单、行为可预测"就够了**，不必背 `ConcurrentBag` 的实现。真正要花力气理解的是"参数怎么调"和"池多大合适"——这才是架构相关的部分。Druid 的卖点是**监控和 SQL 防火墙更丰富**（国内用得多），但 Spring Boot 默认给的是 HikariCP，本章以它为准；两者机制相通，换池主要是换配置和监控面板。

---

## 四、核心参数与默认值 ⭐⭐

下面的默认值**以 HikariCP 官方文档为准**（已核实，见延伸阅读；Spring Boot 不改这些默认，只是加了 `spring.datasource.hikari.` 前缀映射）。单位除注明外都是**毫秒**。

| 参数 | 默认值 | 在调什么 | 记忆要点 |
|------|--------|---------|---------|
| `maximumPoolSize` | **10** | 池最多几条连接（含空闲 + 在用） | **最关键**，决定 DB 并发上限，见第五节 |
| `minimumIdle` | **= maximumPoolSize** | 池至少保持几条空闲 | 默认与最大相等 → **固定大小池**（官方推荐这么用） |
| `connectionTimeout` | **30000（30 秒）** | 借不到连接时最多等多久 | 超时抛异常；下限 250ms |
| `idleTimeout` | **600000（10 分钟）** | 空闲连接多久被回收 | **仅当 `minimumIdle < maximumPoolSize` 才生效**；0=不回收 |
| `maxLifetime` | **1800000（30 分钟）** | 一条连接最长活多久就退休重建 | **必须比 DB 侧 `wait_timeout` 短几秒**（见第七节坑） |
| `keepaliveTime` | **120000（2 分钟）** | 多久给空闲连接 ping 一次保活 | 必须 < `maxLifetime`；防被网络/DB 静默断开 |
| `validationTimeout` | **5000（5 秒）** | 存活检测最多花多久 | 必须 < `connectionTimeout` |
| `leakDetectionThreshold` | **0（关闭）** | 连接借出超过多久打泄漏告警 | 排查"连接忘还"时临时开，如 2000～60000 |
| `autoCommit` | **true** | 借出连接的默认自动提交 | Spring 管事务时会按需接管，一般不用动 |
| `initializationFailTimeout` | **1** | 启动拿不到初始连接的处理 | >0 启动即失败（fail-fast）；<0 后台重试 |

> `minimumIdle` 默认等于 `maximumPoolSize` 这条很多人不知道：**HikariCP 默认是"固定大小池"**——一开始就把 `maximumPoolSize` 条连接备着，不随空闲收缩。官方明确推荐这么用（响应突发流量最快、行为最稳）。只有你显式把 `minimumIdle` 设得比 `maximumPoolSize` 小，`idleTimeout` 才会来回收多余空闲连接。
>
> ⚠️ `keepaliveTime` 的默认值在 HikariCP 历史版本里变过（早期为"禁用"，现行文档为 120000）。本章按**官方现行文档**记 120000；生产中不确定就显式配一个明确值，别赌默认。此点标注为**以你所用 HikariCP 版本实际为准**。

### 4.1 在 Spring Boot 里怎么配

Spring Boot 里连接池配置挂在 `spring.datasource.hikari.*`：

```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/mall?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=UTF-8
    username: root
    password: root123456
    driver-class-name: com.mysql.cj.jdbc.Driver
    hikari:
      pool-name: MallHikariPool          # 日志/监控里好认
      maximum-pool-size: 10              # 池上限（本章重点，别随手写大）
      minimum-idle: 10                   # 与最大相等 = 固定大小池
      connection-timeout: 30000          # 借不到连接等 30s
      max-lifetime: 1740000              # 29 分钟，比 MySQL 默认 wait_timeout(8h) 或你设的值短
      keepalive-time: 120000             # 2 分钟保活
      # idle-timeout 仅在 minimum-idle < maximum-pool-size 时才有意义
```

> Spring Boot 会自动装配一个 `HikariDataSource`，**不需要**你手写 `@Bean`。上面这些不配也能跑（走默认值），配置的意义是"让取值有据可依"，这正是本模块验收要问的"连接池参数有配置且能说清取值理由"。

---

## 五、连接池不是越大越好 ⭐⭐⭐（本章的"魂"）

这是本章最反直觉、也最像架构题的一点。直觉是"连接越多并发越高"，**恰恰相反**。

### 5.1 为什么小池反而快

数据库真正能"同时干活"的并发，受限于**CPU 核数、磁盘 I/O、网络**这三样物理资源，不是连接数。核心推理链：

1. 一个 CPU 核在某一时刻只能真正执行一个线程，"同时跑几百个线程"是操作系统时间片切换的**假象**；
2. 线程数一旦超过核数，多出来的线程不会让你更快，反而带来**上下文切换开销**，越加越慢；
3. 之所以连接数可以略多于核数，是因为查询会因磁盘/网络 I/O **阻塞**，阻塞时 CPU 可以去干别的线程的活；
4. 所以最优的活跃连接数，大致就在"核数 × 2 + 有效磁盘数"附近，**再多就是给数据库添乱**。

一个被反复引用的实测结论（Oracle 性能团队的演示，见延伸阅读）：把连接数从两千多**降到几十**，响应时间不升反降、吞吐更好。原因就是上面这条——**过多连接让数据库把资源耗在调度和争抢上，而不是干活。**

### 5.2 池大小公式（起点，不是标准答案）

PostgreSQL 项目给出、被广泛借鉴的经验公式：

```
连接数 ≈ (CPU 核数 × 2) + 有效磁盘数
```

- **核数不含超线程**（HT 逻辑核不算）；
- **有效磁盘数**：数据全在内存缓存时约等于 0，缓存命中率越低越接近实际磁盘数；
- 举例：4 核 + 1 块盘 → `4×2+1 = 9`，取整 **10**——这也正是 HikariCP 默认 `maximumPoolSize=10` 的由来。

> 这是**起点**，不是标准答案。真正的池大小要**压测**：在这个值附近上下调，看 QPS 和响应时间的拐点。系统里若混着"长事务"和"短查询"，常见做法是**拆两个池**（一个跑批处理/长任务，一个跑实时查询），别用一个大池硬扛。

### 5.3 避免"池锁死"的最小池大小

还有一种约束：如果**一个业务线程会同时握住多条连接**（比如一个方法里嵌套开了两个需要各自连接的操作），池太小会互相等对方的连接**死等**。避免死锁的最小池大小公式：

```
池大小 = 线程数 × (每线程同时持有的连接数 − 1) + 1
```

例：最多 8 个线程、每线程要同时用 3 条连接 → `8 × (3−1) + 1 = 17`。**这只是"不死锁的下限"，不是最优值。** 更好的办法通常是改应用，别让一个线程同时抓多条连接。

---

## 六、怎么"看见"连接池：监控 ⭐

连接池是运行时状态，出问题（慢、超时、泄漏）时必须能看到指标。Spring Boot 用 **Actuator + Micrometer** 暴露 HikariCP 指标。

引入 `spring-boot-starter-actuator` 后，开启端点：

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,metrics,prometheus
  metrics:
    tags:
      application: product-service
```

关键指标（`GET /actuator/metrics/{name}`）：

| 指标名 | 含义 | 看它干嘛 |
|--------|------|---------|
| `hikaricp.connections` | 池里总连接数 | 是否达到 `maximumPoolSize` |
| `hikaricp.connections.active` | 正在被使用的连接数 | **常年贴近上限 = 池可能不够或有慢 SQL/长事务占着不放** |
| `hikaricp.connections.idle` | 空闲连接数 | 长期为 0 → 池被打满 |
| `hikaricp.connections.pending` | **正在排队等连接的线程数** | **> 0 就说明有请求在等连接**，是池不够/被占满的直接信号 |
| `hikaricp.connections.acquire` | 获取连接耗时（计时器） | 借连接是不是变慢了 |
| `hikaricp.connections.usage` | 连接被持有的时长 | 持有时间长 = 事务/查询偏慢 |
| `hikaricp.connections.timeout` | 借连接超时的次数 | **> 0 = 已经有请求因拿不到连接失败** |

> 排查口诀：`active` 顶到上限 + `pending` 持续 > 0 + `timeout` 在涨 → **要么池太小，要么下游 SQL 慢/事务太长把连接占住了**。先别急着调大池，**先查是不是有慢 SQL 或长事务**（回到 04/05/06 章）——盲目调大池往往只是把压力转嫁给数据库。

---

## 七、常见坑与误区 ⚠️

| 坑 / 误区 | 真相 |
|---|---|
| 连接池越大并发越高 | **反了**。超过 DB 物理并发能力后，越大越慢，还可能压垮 DB（`max_connections`、内存） |
| `maximum-pool-size` 设几百上千更稳 | 灾难。几十条通常就够；大池把 CPU 耗在调度争抢上（第五节） |
| `maxLifetime` 随便设或不设 | **必须比数据库/中间件的连接空闲上限短几秒**。MySQL 有 `wait_timeout`（默认 8 小时，但云 RDS、代理、防火墙常调到几分钟）。池以为连接还活着、DB 早断了 → 借出去就报 `Communications link failure` |
| `connection.close()` 会真关连接 | 池化连接的 `close()` 是**归还到池**，物理连接不断（第二节） |
| 连接借了忘还没事 | **连接泄漏**：借出不还，池被慢慢耗光，最终全体 `timeout`。用 `leakDetectionThreshold` 揪出没还的调用栈 |
| 池满了就调大池 | 先查根因：**慢 SQL、长事务、忘还**都会占住连接。不查根因盲目扩池 = 把问题推给 DB |
| `idleTimeout` 一定会回收空闲连接 | 只有 `minimum-idle < maximum-pool-size`（非固定池）时才生效；默认固定池下它不起作用 |
| 连接池能替代慢查询优化 | 不能。池只解决"建连接贵"，解决不了"SQL 本身慢"。慢 SQL 会长时间占住连接，反而**放大**池压力 |
| 每个微服务实例的池大小要设成能顶总并发 | 记住**池是每实例的**：10 个实例 × 池 20 = 数据库要扛 200 连接。算 DB 连接数要**乘以实例数**（呼应"实例数增长后的影响"） |

---

## 八、把连接池接回主线：连接、事务、锁是一根链

06 章讲锁时反复提"长事务持锁"。把连接补进来，这根链就完整了：

```
一个请求 → 借一条连接 → BEGIN 开事务 → 加锁执行 SQL → COMMIT 放锁 → 还连接
                     └──────── 这段时间，连接被占住、锁被持有 ────────┘
```

- **事务越长 → 连接被占越久 + 锁持有越久**：一个慢事务同时消耗"连接"和"锁"两种稀缺资源。所以 05/06 章的"事务要短"，在连接池视角有了第二重意义——**短事务才能让小连接池转得快**。
- **慢 SQL 的双重伤害**：既拖长响应，又长时间占住连接，让池的有效容量变小、`pending` 上升。这就是为什么"连接池调优"经常最后落到"先把慢 SQL 和长事务治了"（04/05/06 章）。
- 这些行为真正写进 `product-service` 是**第 08 章（持久层集成，连接池随 `spring-boot-starter-jdbc`/MyBatis 生效）+ 第 10 章（落地改造，把内存存储换成 MySQL）**。本章先把机制和参数讲透，作业在一个**独立最小实验工程**里把池"跑起来、看出来、压出来"，**不动 delivered 的 `product-service`**。

---

## 九、小结

| 知识点 | 记住这一句 |
|---|---|
| 为什么要池 | 建连接（握手+认证+分配资源）很贵，现建现关扛不住高并发；池 = 预建复用 + 封并发上限 |
| 借还机制 | 借一条、用完还（`close()` 是还不是关）；没空闲且池满就排队等 `connectionTimeout` |
| HikariCP | Spring Boot 默认池，快而轻；现阶段记住"默认、够快、可预测"即可 |
| 最关键参数 | `maximumPoolSize`（并发上限）、`connectionTimeout`（等多久）、`maxLifetime`（连接寿命） |
| 默认值 | 池 10、等 30s、空闲回收 10min、寿命 30min、固定大小池（minIdle=maxPool） |
| 池不是越大越好 | 受限于 CPU/磁盘/网络；公式 `核数×2+有效磁盘数` 作起点，靠压测定拐点 |
| maxLifetime | 必须比 DB `wait_timeout` 短几秒，否则借到已被 DB 断开的死连接 |
| 监控 | `active` 贴上限 + `pending`>0 + `timeout` 涨 = 池不够或被慢 SQL/长事务占住 |
| 主线 | 连接、事务、锁是一根链；短事务 + 快 SQL 才能让小池高效运转 |
| 每实例 | 池是每实例的，算 DB 总连接数要乘以实例数 |

---

## 十、自检问题

不查资料，先口头回答：

1. 建立一个数据库连接主要花在哪几步？为什么"现建现关"扛不住高并发？
2. 连接池的"借还"是怎么回事？你代码里的 `connection.close()` 到底做了什么？
3. 池满了、又没有空闲连接时，新请求会怎样？和哪个参数有关？超时会发生什么？
4. `maximumPoolSize` 默认多少？`minimumIdle` 默认多少？"固定大小池"是什么意思？
5. 为什么说"连接池不是越大越好"？用 CPU/磁盘/网络的角度解释一遍。
6. 池大小的经验公式是什么？4 核 1 盘大概取多少？这个值是标准答案吗？
7. `maxLifetime` 为什么必须比数据库的 `wait_timeout` 短？不这么设会出什么故障？
8. 想判断"连接池是不是不够用了"，看哪几个 Actuator 指标？看到 `pending>0` 且 `timeout` 在涨，第一步该查什么？
9. 连接泄漏是什么？用什么参数排查？
10. 从"连接—事务—锁"这根链解释：为什么长事务和慢 SQL 会让连接池雪上加霜？

答不上 3、5、7、8 的，回看第二、五、七、六节——它们是"能不能把连接池配对、出问题会排查"的分水岭。

---

## 十一、延伸阅读

- [HikariCP 官方 README · Configuration](https://github.com/brettwooldridge/HikariCP)（各参数含义与默认值的权威出处，本章默认值据此核实）
- [HikariCP Wiki · About Pool Sizing](https://github.com/brettwooldridge/HikariCP/wiki/About-Pool-Sizing)（"池越小越快"的原理、`核数×2+有效磁盘数` 公式、防死锁最小池公式，本章第五节据此）
- [Spring Boot Reference · Configure a Custom DataSource / Connection Pool](https://docs.spring.io/spring-boot/reference/data/sql.html)（`spring.datasource.hikari.*` 配置、HikariCP 作为默认池）
- [MySQL 8.4 Reference · Server System Variables `wait_timeout` / `max_connections`](https://dev.mysql.com/doc/refman/8.4/en/server-system-variables.html)（DB 侧连接上限与空闲超时，配 `maxLifetime` 时对照）

> 连接池参数的"最优值"高度依赖硬件、SQL 特征和实例数，**没有放之四海皆准的数字**。本章给的是原理和起点值；任何具体取值都应在你的环境里**压测**得出。默认值以你所用 HikariCP / Spring Boot 版本实际为准。Content was rephrased for compliance with licensing restrictions.

---

## 下一步

完成[作业 07 · 连接池 HikariCP 实战](../作业/07-连接池HikariCP实战.md)。核心目标：

1. **实验线（experimental）**：在提供的最小实验工程 `homework/experimental/hikari-pool-lab/` 里，连上 `mysql84`，用 Actuator 把连接池指标**看出来**；把 `maximum-pool-size` 调到很小 + 并发跑"慢查询"，**亲手复现连接排队和 `connectionTimeout` 超时**；观察 `maxLifetime`、泄漏检测的效果。
2. 本章**不新增 delivered 正式代码**。连接池真正配进 `product-service` 是第 08 章（持久层集成）+ 第 10 章（落地改造）的事。

> 下一章 **M02-08 持久层选型与集成**：把裸 JDBC 换成 MyBatis-Plus（主）/ Spring Data JPA（对照），连接池随之在 `product-service` 里真正生效——届时会先核实 MyBatis-Plus 对 Spring Boot 4 的版本兼容性（README 已标注此风险点）。
