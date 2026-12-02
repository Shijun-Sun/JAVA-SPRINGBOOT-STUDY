# M02 · 关系型数据库 MySQL 与持久层

> 模块定位：**架构师的水位线基本由这一块决定**。M01 把工程骨架搭好了，但数据还躺在
> 内存的 `HashMap` 里——进程一停就全没了、多实例各存各的、没法查询统计。这个模块
> 要把数据真正**落到 MySQL**，并搞清楚"数据在磁盘上到底怎么存、索引为什么快、
> 事务和锁在并发下怎么表现、慢 SQL 怎么优化"。
>
> 前置：M01（product-service 骨架，内存存储、分层、统一响应、测试安全网）
> 预计周期：2.5 ~ 3 周（本模块最重，慢一点没关系）

---

## 一、模块目标（学完要能做到）

原理层面：
- 说清 InnoDB 一行数据从"磁盘上的页"到"内存里的对象"的完整路径
- 说清 B+ 树为什么适合做数据库索引，聚簇索引和二级索引差在哪、什么是回表
- 说清联合索引的最左前缀，能判断一条 SQL 会不会走索引、为什么失效
- 说清四种事务隔离级别各自防住了什么、MVCC 是怎么实现"读不加锁"的
- 说清行锁、间隙锁、Next-Key Lock 与死锁的成因和排查

工程层面：
- 会设计电商核心域的库表（商品 SPU/SKU、分类、库存），字段类型和索引选得出理由
- 会用 `EXPLAIN` 读执行计划，定位并优化一条真实的慢 SQL
- 会用 Flyway 做版本化的 schema 迁移，而不是手动改库
- 把 `product-service` 的内存存储换成 MySQL（MyBatis-Plus 为主，JPA 作对照），测试安全网仍然全绿
- 理解连接池 HikariCP 的关键参数，能解释"连接数不是越大越好"

---

## 二、章节清单

| 章节 | 主题 | 状态 |
|------|------|------|
| 00 | **SQL 实操训练营**（第 1~4 章巩固 + 基础实操 + 面试高频 + 易踩坑，配真实 MySQL） | ✅ 已出（常驻训练场，随后续章节追加） |
| 01 | 电商数据建模与库表设计（SPU/SKU、范式与反范式、字段类型选型） | ✅ 已出 |
| 02 | InnoDB 存储结构与 B+ 树（页、聚簇索引、二级索引、回表） | ✅ 已出 |
| 03 | 索引设计与最左前缀原则（联合索引、覆盖索引、索引失效） | ✅ 已出 |
| 04 | EXPLAIN 与慢查询优化（执行计划、慢日志、优化实操） | ✅ 已出 |
| 05 | 事务、隔离级别与 MVCC（ACID、四级隔离、快照读 vs 当前读） | ✅ 已出 |
| 06 | 锁：行锁 · 间隙锁 · Next-Key · 死锁排查 | ✅ 已出 |
| 07 | 连接池 HikariCP（连接池原理与参数调优） | ✅ 已出 |
| 08 | 持久层选型与集成（MyBatis-Plus 主 / Spring Data JPA 对照） | ✅ 已出 |
| 09 | Flyway 版本化迁移（schema 版本管理） | ✅ 已出 |
| 10 | 落地改造：product-service 内存存储换 MySQL（**交付重点**，正式交付、阻塞推进） | ✅ 已出；**delivered 已由 AI 在"推进到下一步"授权下补齐并验证**（待你 Review 确认） |
| 11 | 主从复制与读写分离入门（原理 + 一主一从实验 + Spring 读写分离） | ✅ 已出 |
| 12 | 分库分表入门（原理，为 M08/M11 铺垫） | ✅ 已出（纯原理章，无必做作业） |

> 讲义按你的推进速度逐章发布，不提前堆空文件。
> 版本兼容性提醒：**MyBatis-Plus / Spring Cloud Alibaba 等国内生态对 Spring Boot 4 的适配进度不一**。
> **第 08 章已核实（2026-09，官方 baomidou.com）：MyBatis-Plus 自 3.5.13 起提供 Spring Boot 4 专用 starter
> `mybatis-plus-spring-boot4-starter`（当前 3.5.17），分页需额外引 `mybatis-plus-jsqlparser`；已在
> `persistence-lab` 实测跑通 CRUD/分页/乐观锁，无需退回 Boot 3.5。** 后续 Spring Cloud Alibaba 相关章节
> 若遇适配问题，仍按"卡住就退回 Boot 3.5 做对照并讲清差异"处理——版本迁移本身就是架构师的必修课。

---

## 三、作业清单

| 作业 | 主题 | 对应章节 | 状态 |
|------|------|---------|------|
| 01 | 商品域库表设计与 DDL（SPU/SKU/分类建模） | 01 | ✅ 已交付（4 张表 DDL 语法修正 + `商品域建模说明.md` 补齐；未在真实 MySQL 执行，本章重设计经用户同意跳过执行验证） |
| 02 | InnoDB 存储结构与索引原理验证（分析 + EXPLAIN 观察） | 02 | ✅ 已出（纯原理章，作业全为知识点实验/分析题，落 experimental，不阻塞推进） |
| 03 | 索引设计与最左前缀原则实战（补商品域查询索引 + 最左前缀/失效分析） | 03 | ✅ 已交付（正式交付线已补齐：`category`/`spu`/`sku` 查询索引写入 delivered schema、设计说明第四节更新为真实索引记录，已在真实 MySQL 8.4 建表 + `information_schema` 核对索引列顺序通过，**门禁通过**；experimental 分析/观察线由学员完成） |
| 04 | EXPLAIN 与慢查询优化实战（执行计划读写、深分页、慢日志、优化前后对比） | 04 | ✅ 已出（以真实 MySQL 上的观察/诊断为主，落 experimental；不新增 delivered，落地改造是第 10 章重点） |
| 05 | 事务、隔离级别与 MVCC 实战（双会话复现脏读/不可重复读/快照读vs当前读/扣库存/幻读缝隙） | 05 | ✅ 已出（双会话并发观察实验，落 experimental `txn-isolation-lab/`；不新增 delivered，事务落地是第 08/10 章） |
| 06 | 锁实战（两会话 + `data_locks` 观察记录锁/间隙锁/Next-Key、无索引锁全表、RC 无间隙锁、死锁复现与日志排查） | 06 | ✅ 已出（锁机制观察 + 排查训练，落 experimental `lock-lab/`；不新增 delivered，锁落地是第 08/10 章） |
| 07 | 连接池 HikariCP 实战（Actuator 看指标、复现池耗尽+`connectionTimeout`、调大池对比、`maxLifetime` vs `wait_timeout`、泄漏检测、池大小/事故分析） | 07 | ✅ 已出（连接池机制观察 + 参数调优，配可运行脚手架 `homework/experimental/hikari-pool-lab/`：Spring Boot 4.1 连 mysql84，已验证编译/启动/连库/池耗尽复现通过；不新增 delivered，连接池落地是第 08/10 章） |
| 08 | 持久层集成实战（MyBatis-Plus 集成 Boot 4、CRUD/条件查询/物理分页/乐观锁、读懂生成 SQL、MP vs JPA 选型） | 08 | ✅ 已出（持久层框架集成 + 选型，配可运行脚手架 `homework/experimental/persistence-lab/`：Spring Boot 4.1 + MyBatis-Plus 3.5.17 连 mysql84，已验证 CRUD/分页/乐观锁全跑通；不新增 delivered，落地改造是第 10 章） |
| 09 | Flyway 版本化迁移实战（首次迁移读历史表、checksum 校验失败、V3~V5 自写脚本并整库重放、MySQL DDL 半成功复现与恢复、baseline 接入已有库、R__/out-of-order、发布风险分析） | 09 | ✅ 已出（迁移机制观察 + 故障恢复训练，配可运行脚手架 `homework/experimental/flyway-lab/`：Spring Boot 4.1 + Flyway 12.4.0 连 mysql84 独立库 `flyway_lab`；checksum 失败、半成功、repair、baseline、R__、out-of-order、clean 默认禁用均已在真实 MySQL 8.4 实测；不新增 delivered，schema 正式交给 Flyway 管理是第 10 章） |
| 10 | 落地改造实战（抽接口、Flyway 接管 4 张表、三环境数据源与连接池、PO+Mapper+Repository 切换、搬家差异设防：时间精度/价格范围/LIKE 通配符/SKU 并发、测试隔离、`mall` baseline、EXPLAIN、交付记录） | 10 | ✅ **已交付并通过门禁验证**（2026-11-18，由 AI 在讲师"推进到下一步"授权下补齐 `homework/delivered/product-service/`：`mvn clean test` 连跑两次均 52 个测试全绿；空库 V1–V4 重放成功；`mall` 与重放库 `SHOW CREATE TABLE` 逐表一致后 baseline=4；重启后数据仍在；变异验证 4 个修复均被测试抓到。详见 `docs/db/落地改造记录.md`。**不等于讲师验收**；任务九乐观锁、任务十软删除待你确认，未做） |
| 11 | 主从复制与读写分离实战（读懂复制状态/线程/binlog、只读保护、复制延迟复现、复制中断与恢复+游离 GTID、复制不是备份、**Spring 路由数据源**、读己之写、半同步/从库故障进阶、引入时机分析） | 11 | ✅ 已出（复制机制观察 + 读写分离实现，配可运行脚手架 `homework/experimental/replication-lab/`：MySQL 8.4 双容器 GTID 复制 + Spring Boot 4.1 最小应用；复制建立、`super_read_only`、5 秒延迟读旧数据、1062 中断与恢复、游离 GTID、`Lazy` 代理缺失导致读事务仍走主库、半同步插件名、8.4 旧命令移除均已实测；起点验证：读写事务都落主库；不新增 delivered：product-service 暂无读写分离需求，见讲义第七节） |
| 12 | 分库分表入门（无作业） | 12 | ⏭ **无作业**（原理章；按讲师要求跳过实验线。讲义第八节的 SQL 小实验可选。路由、跨分片查询、深分页、扩容迁移量、聚合、雪花 ID 位数、JavaScript 精度、基因法均已在 MySQL 8.4 / Node 22 上实测；不新增 delivered） |
| 训练营 | SQL 实操训练营（6 组分主题练习，覆盖 1~4 章 + 基础 + 面试 + 踩坑） | 00 | ✅ 已出（脚手架 `homework/experimental/sql-practice-lab/`：MySQL 8.4 环境 + 两套种子数据已验证可跑；练习默认不给答案 SQL） |

> 后续作业随章节发布。
> **2026-11 讲师指示：非交付（experimental）的作业可以跳过，只保证 delivered 的交付。** 因此 02、04～09、11 的实验线作业不再逐个催办，是否补做由你自己决定；M02 唯一的正式交付作业是 01、03、10，均已完成。

---

## 四、模块验收清单（预告，随章节推进逐步补全）

代码产出：
- [x] `product-service` 的商品数据落到 MySQL，CRUD/分页/关键字查询走真实 SQL，测试安全网仍全绿（AI 自报，待讲师验收）
- [x] Flyway 管理商品域全部表结构，`mvn flyway:info` 能看到迁移版本（AI 自报，待讲师验收）
- [ ] 至少完成一次真实的"慢 SQL → 加索引 → EXPLAIN 对比"优化，有前后数据
- [x] 连接池参数有配置且能说清取值理由（理由写在 `落地改造记录.md` 第 3 节，待讲师验收）

口头考核（随机抽问）：
- [ ] 聚簇索引和二级索引的区别？什么是回表？怎么避免？
- [ ] 联合索引 `(a, b, c)`，`WHERE b = ? AND c = ?` 会走索引吗？为什么？
- [ ] RR 隔离级别下，MVCC 的快照是什么时候生成的？快照读和当前读分别用在哪？
- [ ] 一条 `UPDATE ... WHERE 非索引列` 在 RR 下会锁什么？为什么可能锁全表？
- [ ] 金额为什么不能用 float/double？主键为什么建议用 BIGINT 自增或分布式 ID？
- [ ] 连接池最大连接数设成 500 会有什么问题？

---

## 五、环境准备

本模块需要一个可连接的 MySQL 8.4——**已用 Docker 起好**：

| 项 | 值 |
|----|----|
| 容器 | `mysql84`（`mysql:8.4`，`utf8mb4` / `utf8mb4_0900_ai_ci`） |
| 连接 | `localhost:3306`，`root` / `root123456`，库 `mall` |
| 数据卷 | `mysql84-data`（重启不丢数据） |
| 已建表 | 商品域 `category` / `spu` / `sku` / `product`（含 03 章补的查询索引）。**自第 10 章起由 Flyway 管理**（`flyway_schema_history`，基线版本 4），DDL 只在 `product-service/src/main/resources/db/migration/` |

- 连接、灌数据、重置的完整操作看训练营脚手架：`homework/experimental/sql-practice-lab/README.md`；
- 客户端可以用 IDEA 自带的 Database 面板、DBeaver 或命令行 `mysql`（图形界面看结果最直观）；
- 容器丢了用脚手架 README 末尾的 `docker run` 命令重建；Compose 编排到第 10 章落地时给出。

> 前几章（01~06）以**原理 + SQL 手写验证**为主，一个能连的 MySQL 就够；
> 到第 08 章接持久层框架、第 10 章落地改造时，才需要把连接配进 `product-service`。

---

## 六、和实战项目的对照点

学完本模块，去 `项目实战/` 的 mall 源码里对照：
- 它的商品域表结构（`pms_product`、`pms_sku_stock` 等）是怎么拆 SPU/SKU 的
- Mapper XML 里的 SQL 写法、有没有 N+1 查询、分页怎么做的
- 有没有慢查询、索引建得合不合理
- 事务注解 `@Transactional` 用在哪一层、传播行为怎么设的
---
## 七、路径变更说明（第 10 章起）
商品域 DDL 原来在 `homework/delivered/product-service/docs/db/schema-{category,spu,sku,product}.sql`，**第 10 章已用 `git mv` 移入 Flyway 迁移目录**，内容未改，同一份 DDL 不再存两份：
| 原文件 | 现在 |
|--------|------|
| `docs/db/schema-category.sql` | `src/main/resources/db/migration/V1__create_category.sql` |
| `docs/db/schema-spu.sql` | `src/main/resources/db/migration/V2__create_spu.sql` |
| `docs/db/schema-sku.sql` | `src/main/resources/db/migration/V3__create_sku.sql` |
| `docs/db/schema-product.sql` | `src/main/resources/db/migration/V4__create_product.sql` |
01～03 章作业文档里出现的旧文件名是当时的历史交付记录，保持原样；按上表对照即可。以后改表结构只能**新增更高版本**的迁移脚本，不能改已执行的脚本（M02-09）。
