# M02-09 · Flyway 版本化迁移（schema 的版本管理）
> **预计阅读时间**：90～120 分钟（概念不多，但 MySQL 上的失败恢复和已有库接入要读细）
> **配套作业**：[作业 09 · Flyway 版本化迁移实战](../作业/09-Flyway版本化迁移实战.md)
> **版本基线**：Spring Boot 4.1.0、Flyway 12.4.0（Boot BOM 管理）、MySQL 8.4（本章行为均在 `flyway-lab` 实测）
> **前置**：[M02-01 建模](../../01-电商数据建模与库表设计/学习/01-电商数据建模与库表设计.md)（商品域 DDL）、[M02-03 索引](../../03-索引设计与最左前缀原则/学习/03-索引设计与最左前缀原则.md)（schema 里的索引）、[M02-08 持久层集成](../../08-持久层选型与集成/学习/08-持久层选型与集成.md)（代码已经能连库）
> **本章目标**
> - 说清"手动执行建表 SQL"在多人、多环境、多实例下会出什么事故，以及版本化迁移解决的是哪一类问题
> - 讲清 Flyway 的工作模型：**脚本命名 → 历史表 `flyway_schema_history` → checksum 校验 → 按版本顺序执行**
> - 会在 Spring Boot 4 里集成 Flyway（依赖、配置），并知道 Boot 4 / Flyway 12 相对旧资料的差异
> - 掌握**MySQL 特有的坑**：DDL 隐式提交，迁移中途失败不会回滚，库会停在"半成功"状态——以及怎么恢复
> - 会把**已经有表的库**接入 Flyway（baseline），这是第 10 章落地改造要用的操作
> - 能回答团队协作与发布层面的问题：版本号冲突、迁移与应用发布的先后、向后兼容
> - 明确本章边界：在独立实验工程里把机制摸透；把 `product-service` 的 schema 正式交给 Flyway 管理是第 10 章
---
## 一、我们在解决什么问题：schema 也是代码，却没人管它 ⭐
到现在为止，商品域的表是这样来的：你在 `delivered/product-service/docs/db/` 里写了 4 份 `schema-*.sql`，然后**手动**在 MySQL 里执行。个人学习够用，放到真实团队里，下面这些事故每个月都会发生：
| 场景 | 手动执行 SQL 时发生什么 |
|------|-------------------------|
| 开发 A 给 `spu` 加了一列，代码已合并 | 开发 B 拉代码后启动，报 `Unknown column 'subtitle'`，要问"谁改了库？改了什么？" |
| 测试环境、预发、生产三套库 | 每套库的结构各不相同，谁也说不清"生产现在到底是哪一版 schema" |
| 上线当天 | 要有人记得"先执行这 3 条 SQL，再发应用"。漏一条就是事故；顺序错也是事故 |
| 应用扩到 3 个实例 | 每个实例都想"启动时建表"，同时跑，互相冲突 |
| 想重建一套新环境 | 要翻聊天记录、工单、各个人的笔记，拼出当年所有的 `ALTER` |
根因只有一个：**应用代码有版本控制，数据库结构没有**。代码回到某个提交，库不会跟着回去；库被人改了，代码不知道。
**版本化迁移（Database Migration）的思路**：把每一次 schema 变更写成一个**有版本号、只增不改、进 Git 的脚本**，由工具负责记录"这个库已经执行到哪个版本"，并按顺序补齐没执行过的脚本。这样：
- **库结构 = 初始空库 + 所有迁移脚本按顺序执行的结果**，可重放、可追溯、可 code review；
- 任何环境（开发、测试、生产、新同事的本机）启动时，自动追到同一个版本；
- "谁在什么时候改了什么"在 Git 和历史表里都能查到。
> 对前端同学的类比：这相当于给数据库加了一份 `package-lock.json` + 一条只允许追加的提交历史。区别是——前端 lock 文件错了可以删掉重装，**数据库里有真实数据，不能删了重来**，所以"只增不改"这条纪律比前端严格得多。
Flyway 是这一类工具里最主流、上手最轻的一个（另一个常见的是 Liquibase，用 XML/YAML 描述变更；Flyway 直接写 SQL，对 SQL 熟的团队更直观）。本章只讲 Flyway。
---
## 二、Flyway 的工作模型 ⭐⭐
### 2.1 迁移脚本与命名
脚本放在 `src/main/resources/db/migration/`（默认位置），文件名**必须**符合规则，Flyway 靠文件名识别版本：
```
V1__create_category.sql        版本化迁移：V + 版本号 + 两个下划线 + 描述 + .sql
V2__create_spu.sql
V3__add_spu_subtitle.sql
R__v_spu_onsale.sql            可重复迁移：R + 两个下划线 + 描述 + .sql（没有版本号）
```
| 类型 | 前缀 | 执行规则 | 典型用途 |
|------|------|----------|----------|
| **Versioned** 版本化 | `V<版本>__` | 每个版本**只执行一次**，按版本号从小到大 | 建表、加列、加索引、数据订正 |
| **Repeatable** 可重复 | `R__` | **内容变了（checksum 变）就重新执行**，在所有版本化迁移之后跑 | 视图、存储过程等"可以整体重建"的对象 |
命名里最容易写错的两点：**描述前是两个下划线**（`V3_add.sql` 单下划线不识别）；**版本号里的点会被当分隔符**（`V1.1` 就是 1.1，版本比较是按数字段，不是字符串）。
### 2.2 历史表：Flyway 的"记账本"
第一次迁移时，Flyway 会在目标库里自动建一张 `flyway_schema_history`。我们在实验里实测到的内容：
```
installed_rank | version | description     | type | script                  | checksum    | success
1              | 1       | create category | SQL  | V1__create_category.sql | -470855969  | 1
2              | 2       | create spu      | SQL  | V2__create_spu.sql      | -1323952786 | 1
```
每一列的意义：
| 列 | 含义 |
|----|------|
| `installed_rank` | 执行顺序编号，递增 |
| `version` | 版本号；可重复迁移没有版本，这里是 `NULL` |
| `description` | 文件名里的描述（下划线变空格） |
| `script` | 脚本文件名 |
| `checksum` | **脚本内容的校验和**——整个机制的安全核心，见 2.3 |
| `installed_on` / `execution_time` | 何时执行、耗时 |
| `success` | 是否执行成功。**`0` 表示这次迁移失败过**，第四节专讲 |
Flyway 判断"库当前在哪个版本"，就是看这张表里 `success=1` 的最大版本号。**这张表就是库的版本号**，所以它和业务表一样重要，不要手动改、不要手动删（除非你明确在做 `repair`）。
### 2.3 checksum：为什么"已执行的脚本不能改" ⭐
每次迁移前，Flyway 先做一步**校验（validate）**：把磁盘上每个已执行脚本的内容重新算一遍 checksum，和历史表里记的比。**不一样就拒绝继续**。我们在实验里往 V1 末尾只加了一行注释，应用就启动失败：
```
Validate failed: Migrations have failed validation
Migration checksum mismatch for migration version 1
-> Applied to database : -470855969
-> Resolved locally    : 573953854
```
即使只改了注释也会触发，因为 checksum 算的是文件内容，不管你改的是不是"逻辑"。为什么 Flyway 要这么严格？
- 已执行的脚本代表**"这个库是怎么变成现在这样的"的历史**。允许改它，就等于允许篡改历史：你改了 V1，开发库（早就执行过旧版）和新建的测试库（执行新版）从此结构不同，而历史表上两边都写着"V1 已成功"；
- 严格拒绝，逼你养成唯一正确的习惯：**要改结构，新增一个更高版本的脚本，永远不回头改旧脚本**。
> 这条纪律是本章第一重点。修正已上线的错误，写 `V5__fix_xxx.sql`，而不是去改 `V2`。
checksum 报错的正确处理顺序：**先问"我为什么改了已执行脚本"**。多数情况是手滑或 IDE 自动格式化，把文件还原即可。只有在"确认改动无害且已评估各环境影响"时，才用 `flyway:repair` 把历史表里的 checksum 更新成新值（`repair` 只改记账，**不会**重新执行脚本）。把 `repair` 当"让报错消失的按钮"是危险习惯。
### 2.4 一次迁移的完整流程
应用启动时（Spring Boot 在 DataSource 就绪、业务 Bean 使用库之前），Flyway 依次做：
1. 连上库，没有历史表就创建（库非空且没历史表的情况见第五节）；
2. **validate**：已执行的脚本是否都还在、checksum 是否一致、有没有失败遗留；
3. 扫描 `db/migration`，找出**版本号大于库当前版本**的脚本；
4. 按版本号升序逐个执行，每个脚本执行完往历史表写一行；
5. 最后检查可重复迁移的 checksum 有没有变，变了就重新执行；
6. 全部成功，应用继续启动；**任何一步失败，应用启动失败**——这是有意的：宁可不启动，也不要带着对不上的 schema 去处理订单。
> 因为迁移发生在应用启动阶段，**"发布"和"迁移"是同一个动作**：新版本应用一启动，就把库升级到它需要的结构。这个特点是第七节要讨论的发布风险的来源。
### 2.5 多实例同时启动会不会互相踩
3 个实例同时启动，都想迁移怎么办？Flyway 需要保证同一时刻只有一个在执行。我们在 `flyway-mysql` 12.4.0 里看到了基于 MySQL 命名锁的实现（`MySQLNamedLockTemplate`，内部执行 `SELECT GET_LOCK(?, 10)`）：拿到锁的实例执行迁移，其他实例等待，等到锁释放后发现无事可做、直接通过。
> 这是读实现得到的结论，**本章没有做多实例并发对抗测试**。在第 05 章 Nginx 起 3 个实例时可以顺手验证。生产上更稳妥的做法见第七节：迁移也可以作为发布流水线里独立的一步先执行，而不是让所有实例启动时抢。
---
## 三、在 Spring Boot 4 里集成 Flyway
### 3.1 依赖：和你可能搜到的旧资料不一样 ⭐
```xml
<!-- 触发 Spring Boot 自动迁移的 starter（Boot 4 新增的专用 starter） -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-flyway</artifactId>
</dependency>
<!-- MySQL 支持，独立模块，必须单独引 -->
<dependency>
    <groupId>org.flywaydb</groupId>
    <artifactId>flyway-mysql</artifactId>
</dependency>
```
两处和旧教程的差异，务必记住：
1. **Spring Boot 4 把 Flyway 自动配置放进了 `spring-boot-starter-flyway`**（实测它依赖 `spring-boot-flyway` 和 JDBC 相关模块）。旧资料里只引 `flyway-core` 就能自动迁移，在 Boot 4 上**不会触发**，因为自动配置模块没引进来。这个差异和第 08 章 MyBatis-Plus 的 `spring-boot4-starter` 是同一类问题：**Boot 4 做了模块化拆分，从 Boot 3 迁移时要重新核对每个 starter**。
2. **MySQL 支持是独立的 `flyway-mysql` 模块**。只引 `flyway-core` 连 MySQL，会在启动时报数据库类型不被支持。Boot 4.1.0 的 BOM 同时管理 `flyway-core` 和 `flyway-mysql`，版本都不用写（实测 12.4.0）。
> 版本说明：独立数据库模块的拆分是 Flyway 较早版本（10 系列）开始的变化，我没有逐版本验证具体起点，**以官方文档 + 你本机实测为准**。本章的所有行为结论都基于 12.4.0 在 MySQL 8.4 上的实测。
### 3.2 配置
```yaml
spring:
  flyway:
    enabled: true                         # 默认 true
    locations: classpath:db/migration     # 脚本位置，默认值
    baseline-on-migrate: false            # 默认 false：已有表无历史表时拒绝迁移（保护你），第五节专讲
    validate-on-migrate: true             # 默认 true：每次迁移前先校验 checksum
```
最常用的几项，其余看官方文档：
| 配置 | 作用 | 取值建议 |
|------|------|----------|
| `locations` | 脚本目录，可配多个（例如按环境分目录） | 保持默认 |
| `baseline-on-migrate` / `baseline-version` | 已有库接入（第五节） | 接入时临时开，接入完关 |
| `validate-on-migrate` | 迁移前校验 | **永远保持 true** |
| `out-of-order` | 允许执行"版本号小于当前版本"的漏网脚本 | 默认 false，慎开（第六节） |
| `clean-disabled` | 是否禁用 `clean`（**清空整个库**） | 保持默认（禁用）。实测默认下执行 `flyway:clean` 直接报 `has been disabled`，这是 Flyway 为防止误删生产库设的保险 |
### 3.3 命令行工具：不启动应用也能管理迁移
实验工程配好了 `flyway-maven-plugin`，下面这些命令不用启动应用：
| 命令 | 作用 |
|------|------|
| `mvn flyway:info` | 打印迁移状态表：每个脚本的版本、描述、执行时间、状态（Success / Pending / Failed） |
| `mvn flyway:validate` | 只校验，不执行。适合放进 CI，在合并前就拦住 checksum 问题 |
| `mvn flyway:repair` | 修复历史表（删除失败记录、重算 checksum）。**第四节的恢复流程要用** |
| `mvn flyway:baseline` | 对已有库打"基线"标记（第五节） |
`flyway:info` 的输出长这样（本章实测）：
```
| Category  | Version | Description     | Type | Installed On        | State   | Undoable |
| Versioned | 1       | create category | SQL  | 2026-11-17 16:57:46 | Success | No       |
| Versioned | 2       | create spu      | SQL  | 2026-11-17 16:57:46 | Success | No       |
```
第 10 章的模块验收项"`mvn flyway:info` 能看到迁移版本"，就是指这张表。
---
## 四、MySQL 上最重要的坑：DDL 不能回滚 ⭐⭐⭐
### 4.1 现象：失败的迁移会留下"半截"
在支持"DDL 事务"的数据库（如 PostgreSQL）里，一个迁移脚本是一个事务：中间任何一句失败，整个脚本回滚，库回到执行前的样子。
**MySQL 不是这样。** 在 MySQL 里，`CREATE TABLE`、`ALTER TABLE`、`DROP TABLE` 等 DDL 语句会**隐式提交**——每条 DDL 一执行完就已经永久生效，没有"回滚到脚本开始"这回事。
我们在实验里写了一个故意出错的脚本：
```sql
-- 第 1 句：正常建表
CREATE TABLE `sku_tmp_demo` (`id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT, PRIMARY KEY (`id`)) ENGINE=InnoDB;
-- 第 2 句：类型写错，语法错误
ALTER TABLE `spu` ADD COLUMN `no_such_type` NOT_A_TYPE;
```
执行后，真实状态是：
```
-- 日志：Migration of schema `flyway_lab` to version "3 - sku broken" failed!
-- SQL State: 42000  Message: You have an error in your SQL syntax ... near 'NOT_A_TYPE'

show tables:  category / flyway_schema_history / sku_tmp_demo / spu
flyway_schema_history:  rank 3 | version 3 | sku broken | success = 0
```
注意两点：`sku_tmp_demo` 是第 1 句建的表，**还在**；历史表里 V3 被记成 `success = 0`。
`sku_tmp_demo` 表留下来了。此时库处于**"V3 做了一半"**的状态：历史表说 V3 没成功，但库里已经多了 V3 的第一句产物。
### 4.2 后果：不处理就起不来，处理不当会雪上加霜
接下来每次启动应用，Flyway 在校验阶段看到那条 `success=0` 的记录，直接拒绝（实测）：
```
Detected failed migration to version 3 (sku broken).
```
所以你**不能**只把脚本改对就重启，会被那条失败记录拦住。还有一层隐患：就算历史表被清掉，重新从头执行 V3，第 1 句 `CREATE TABLE sku_tmp_demo` 也会因为表已存在而再次失败（这一层是按 MySQL 行为推出来的，实验里是先手动清残留再 repair，没有单独复现）。所以**历史表和库里的残留必须一起处理**。
### 4.3 恢复流程（背下来）
1. **看清现场**：`mvn flyway:info` 看哪个版本 `Failed`；到库里确认**这个脚本到底执行到了哪一句**，哪些 DDL 已经生效、哪些没有；
2. **手动把库还原到"V3 执行之前"的状态**：把残留的东西清掉（本例 `DROP TABLE sku_tmp_demo`）。这一步是**手工的**，工具无法替你判断；
3. **`mvn flyway:repair`**：删掉历史表里 `success=0` 的失败记录（实测会提示 "Successfully repaired schema history table"）；
4. **修好脚本**（repair 把失败记录删掉后，历史表里没有这个版本的成功记录，没有 checksum 可比对，所以可以直接改——这是"只增不改"规则的合理例外：**从未成功执行过的脚本可以改**）；
5. 重新启动，Flyway 把 V3 当作新脚本从头执行。
我们在实验里完整走了这个流程：清掉残留表 → repair → 把 V3 换成正确的脚本 → 启动，成功迁移到 V3。
### 4.4 怎么预防：脚本要"小"
既然 MySQL 的迁移没有原子性，预防就比恢复更重要：
- **一个脚本只做一件事**：一个脚本里一条 DDL（或少数几条紧密相关的）。失败时现场最简单，恢复最容易；
- 不要把"建 5 张表"塞进一个脚本；拆成 5 个版本；
- **数据订正（`UPDATE`/`INSERT`）和结构变更（DDL）分成不同脚本**。DML 在事务里能回滚，DDL 不能，混在一起失败时你分不清谁生效了；
- 生产执行前，先在**和生产同版本的预发库**上完整跑一遍。
> 对比第 05 章：`UPDATE` 是可以 `ROLLBACK` 的，而 `ALTER TABLE` 一执行就提交。这是"事务保护的范围是 DML 不是 DDL"的又一次体现。
---
## 五、已有表的库怎么接入：baseline ⭐⭐
### 5.1 问题
第 10 章要做的事就是它：`mall` 库里**已经有**手动建好的 `category/spu/sku` 表，但没有 `flyway_schema_history`。直接让 Flyway 管它，会发生什么？实测：
```
Found non-empty schema(s) `flyway_legacy` but no schema history table.
Use baseline() or set baselineOnMigrate to true to initialize the schema history table.
```
Flyway 拒绝执行。原因很合理：库不是空的但它不知道库处在哪个版本。如果硬执行 `V1__create_category.sql`，会因为表已存在而失败；更糟的情况是脚本恰好没冲突，却把已有的结构改乱。
### 5.2 baseline：给"已有的现状"盖一个版本章
**baseline（基线）就是告诉 Flyway：这个库当前的结构，等价于"执行完版本 N 之后"的结果，版本 ≤ N 的脚本都当作已执行，从 N+1 开始管。**
```bash
# 库里已有 category、spu 两张表（对应 V1、V2 的结果），把基线打在版本 2
mvn spring-boot:run -Dspring-boot.run.arguments="--spring.flyway.baseline-on-migrate=true --spring.flyway.baseline-version=2"
```
实测结果：历史表出现一行**类型为 `BASELINE`** 的记录，之后才是新脚本：
```
installed_rank | version | description           | type     | success
1              | 2       | << Flyway Baseline >> | BASELINE | 1
2              | 3       | add spu subtitle      | SQL      | 1      ← 版本 > 2 的脚本照常执行
3              | NULL    | v spu onsale          | SQL      | 1
```
注意：版本 1 和 2 的脚本**没有执行**（库里本来就有了），Flyway 只是记了一笔"从版本 2 起"。
### 5.3 baseline 的两个前提（容易出事故）
1. **你声明的基线版本，必须和库的真实结构一致。** Flyway 不会去比对。如果你把基线打在 2，但库里其实缺 V2 里的某个索引，那个索引**永远不会被补上**，也没有任何报错。所以接入前要**手动核对**线上库和 V1~V2 脚本的结果一致（本章的做法：用 `information_schema` 对照索引，第 03 章你已经做过一次）；
2. **基线脚本（V1…V_N）要能"从零重建"。** 它们对已有库来说不会执行，但**新环境**（新同事的本机、新测试库）是空库，会从 V1 执行到底。所以 V1~V_N 必须是真实可执行、结果与线上一致的脚本，不能是为了凑数写的占位文件。
`baseline-on-migrate` 是个"接入阶段"的临时开关：库接入完成、历史表建好后，**应该关掉**，恢复"已有表但无历史表就报错"的保护。
---
## 六、团队协作与版本号策略
### 6.1 版本号怎么取
| 方案 | 示例 | 优点 | 缺点 |
|------|------|------|------|
| 递增整数 | `V1`、`V2`、`V3` | 简单直观，顺序一眼可见 | 两个人同时开分支都写 `V4`，合并时冲突 |
| 时间戳 | `V20261117_1530__add_subtitle` | 并行开发基本不冲突 | 版本号长；合并顺序≠时间顺序时见 6.2 |
> 小团队、改动不频繁：递增整数 + code review 时检查版本号；多人并行频繁改库：时间戳。关键是**团队约定一种并写进规范**，不是哪种更高级。
### 6.2 out-of-order：为什么默认不允许
设想：库当前在 V5。A 的分支里有 `V4_xxx`（合并比 V5 晚）。合并后，库已经在 V5，V4 的版本号"过期"了。默认情况下，Flyway 检测到"有一个版本比库当前版本更低、还没执行的脚本"，会**让应用启动失败，而不是悄悄补执行**。实测（库在 V5，后来出现 `V4`）：
```
Validate failed: Migrations have failed validation
Detected resolved migration not applied to database: 4.
```
`mvn flyway:info` 里这个脚本的状态是 `Ignored`（已有脚本、没执行、版本号落在已执行版本的后面）。同样的场景加上 `--spring.flyway.out-of-order=true` 后，日志出现 `Migrating schema ... to version "4 - add c4" [out of order]`，历史表里 V4 排在 V5 之后（rank 4）。
原因是：V4 和 V5 的先后顺序在其他环境里是"先 V4 后 V5"，这里反过来执行，结构可能不一致。`out-of-order: true` 可以放行，但等于接受"不同环境执行顺序不同"。**默认关闭，出现时先理清谁和谁冲突，再决定是改版本号还是放行。**
### 6.3 可重复迁移 `R__` 的适用范围
实测：往 `R__v_spu_onsale.sql`（一个 `CREATE OR REPLACE VIEW` 视图）追加一行注释后，下一次启动 Flyway **又执行了一次**，历史表里多了一行。因为内容变了，checksum 变了。
- 适合：视图、存储过程、函数——**天然"整体重建、重复执行结果一样"**的对象；
- 不适合：建表、加列——重复执行会报"已存在"。表结构一律用 `V` 脚本。
- 脚本要写成**幂等**的（视图用 `CREATE OR REPLACE VIEW`），否则第二次执行会失败。
---
## 七、生产视角：迁移不只是"能跑"
### 7.1 迁移与应用发布的先后（向后兼容）⭐
Flyway 在应用启动时迁移，这意味着：**新版本应用启动那一刻库就升级了，但老版本实例可能还在跑**（滚动发布时新旧版本并存几分钟）。如果这次迁移是"删列""改列名"，老实例的 SQL 立刻报错。
业界通用的做法叫**扩展—收缩（expand / contract）**，把一次危险变更拆成多次发布：
| 想要的结果 | 危险的一步做法 | 安全做法（分多次发布） |
|-----------|----------------|------------------------|
| 把列 `name` 改名为 `title` | `ALTER ... RENAME COLUMN`，老实例立刻报错 | ① 加新列 `title`，应用双写 → ② 回填历史数据 → ③ 应用改读 `title` → ④ 下个版本再删旧列 |
| 删除一个不用的列 | 直接 `DROP COLUMN` | 先发布"代码不再使用该列"的版本，确认老实例都下线后，再用迁移删列 |
| 给列加 `NOT NULL` | 直接改，老实例插入不带这列就报错 | 先加带默认值的列或可空列，应用都带值后，再收紧约束 |
**规则：迁移脚本对"上一个版本的应用"必须是兼容的。** 加列、加表、加索引通常是安全的；删、改名、改类型、收紧约束是危险的，要走多步。
### 7.2 大表 DDL 的锁与耗时
`ALTER TABLE` 对大表可能执行很久，期间可能阻塞业务。几个要点（概念性，生产前以官方文档和压测为准）：
- MySQL 8 对一部分变更（例如在表末尾加列）支持 `INSTANT`/`INPLACE` 算法，不需要拷贝整表、不长时间阻塞写入；但**不是所有变更都支持**，例如改列类型多数要重建表；
- 大表加索引/改结构，要先评估行数和耗时，必要时用 `gh-ost`、`pt-online-schema-change` 这类在线变更工具，在业务低峰执行。这类工具与 Flyway 如何配合**不在本章展开**，留到第 11/12 章与主从复制、分库分表一起看（主从复制下大表 DDL 会造成从库延迟，是第 11 章的议题）。
- 因此**不要在小库上测过就认为生产能跑**：开发库 100 行、生产 5000 万行，同一条 `ALTER` 是两个量级的事。
### 7.3 没有"回滚脚本"，只有"向前修复"
Flyway 社区版没有自动撤销迁移的能力（撤销迁移 Undo 属于商业版功能，具体版本范围待查官方当前说明）。实践上业界更推荐**向前修复（roll forward）**：上线后发现迁移有问题，写一个新版本脚本去修，而不是试图"回到上一个版本"。
- 原因：DDL 在 MySQL 里本来就无法事务回滚；已经写入的新数据在"回滚"时也会丢；
- 因此迁移上线前的预演（预发库跑一遍）、备份、评估影响面，比"事后回滚预案"更重要。
### 7.4 迁移和 JPA `ddl-auto`、MyBatis-Plus 的关系
- **MyBatis-Plus 不管建表**，它只做 SQL 映射（第 08 章）。表结构应该由 Flyway 这类工具管。
- JPA 有 `spring.jpa.hibernate.ddl-auto=update`，能"根据实体自动改表"。**生产环境不应使用**：它不记账、不可审查、不处理重命名（会当成"删列 + 加列"导致丢数据）。团队用 JPA 时也应该是"Flyway 管 schema，`ddl-auto` 只用 `validate` 校验实体和表对得上"。
- 一个原则：**schema 的唯一来源是迁移脚本，不是代码里的实体，也不是人手敲的 SQL。**
---
## 八、小结
| 知识点 | 记住这一句 |
|---|---|
| 它解决什么 | schema 也要版本控制；脚本进 Git、工具记账、任何环境自动追到同一版本 |
| 脚本命名 | `V<版本>__描述.sql` 只执行一次；`R__描述.sql` 内容变了重跑；两个下划线 |
| 历史表 | `flyway_schema_history` 就是库的版本号，别手动改 |
| checksum | 已执行脚本不能改（连注释都不行）；要改结构，新增更高版本脚本 |
| Boot 4 集成 | `spring-boot-starter-flyway` + `flyway-mysql`；只引 `flyway-core` 在 Boot 4 不会自动迁移 |
| MySQL DDL | 隐式提交，失败不回滚，库停在半成功；`success=0` 会阻止启动 |
| 恢复流程 | 看现场 → 手动清残留 → `flyway:repair` → 修脚本 → 重启 |
| 预防 | 一个脚本只做一件事，DDL 和 DML 分开 |
| baseline | 已有库接入：打基线版本；前提是基线版本与真实结构一致、基线脚本能从零重建 |
| 发布风险 | 新旧版本并存，迁移对旧应用必须兼容：删、改名走 expand/contract 多步 |
| 回滚 | 社区版只能向前修复，上线前预演比事后回滚重要 |
| 本章边界 | 独立实验工程摸透机制；product-service 正式接入是第 10 章 |
---
## 九、自检问题
不查资料，先口头回答：
1. 手动执行建表 SQL 在多人、多环境下会出哪几类问题？版本化迁移解决的是哪一类？
2. `V3__add_x.sql` 和 `R__v_x.sql` 在执行规则上有什么区别？各适合什么？
3. `flyway_schema_history` 里的 `checksum` 是什么？为什么往已执行的脚本里加一行注释应用就起不来？
4. 发现 V2 里有个索引建错了，**正确**的修法是什么？为什么不能直接改 V2？`repair` 能不能用来"解决"这个问题？
5. Spring Boot 4 里集成 Flyway 访问 MySQL，要引哪两个依赖？只引 `flyway-core` 会怎样？
6. 为什么说 MySQL 上迁移失败会留下"半截"？一个有 2 条 DDL 的脚本，第 2 条失败，库和历史表分别是什么状态？
7. 迁移失败后，完整恢复流程是什么？为什么不能直接把脚本改对再重启？
8. 怎么预防"半成功"？脚本应该怎么拆？为什么 DDL 和数据订正要分开？
9. 已有表的库直接接入 Flyway 会怎样？baseline 做了什么？baseline 的两个前提是什么，不满足会有什么后果？
10. 滚动发布时新旧版本应用并存，一条"把 `name` 列改名为 `title`"的迁移会出什么问题？该怎么拆成多次发布？
11. 为什么 Flyway 社区版推荐"向前修复"而不是回滚？上线前应该做什么来降低迁移风险？
12. `baseline-on-migrate` 为什么只应该在接入阶段临时打开？
答不上 3、6、7、9 的，回看第二、四、五节——它们是"迁移用得对不对"的分水岭，也是第 10 章落地改造最容易出事故的地方。
---
## 十、延伸阅读
- [Flyway 官方文档](https://documentation.red-gate.com/fd/flyway-documentation-138346877.html)（概念、命令、配置项的权威来源；脚本命名、`baseline`、`repair`、`out-of-order` 都以这里为准）
- [Spring Boot 参考 · Database Initialization / Flyway](https://docs.spring.io/spring-boot/how-to/data-initialization.html)（Boot 如何执行 Flyway、`spring.flyway.*` 配置项）
- [MySQL 8.4 参考 · Online DDL Operations](https://dev.mysql.com/doc/refman/8.4/en/innodb-online-ddl-operations.html)（哪些 `ALTER` 支持 INSTANT/INPLACE，大表变更前必查）
- [MySQL 8.4 参考 · Statements That Cause an Implicit Commit](https://dev.mysql.com/doc/refman/8.4/en/implicit-commit.html)（DDL 隐式提交的官方清单，本章第四节的依据）
> 版本以你动手时官方文档为准；本章行为结论均基于 2026-11 在 Flyway 12.4.0 + MySQL 8.4 + Spring Boot 4.1.0 上的实测。Content was rephrased for compliance with licensing restrictions.
---
## 下一步
完成[作业 09 · Flyway 版本化迁移实战](../作业/09-Flyway版本化迁移实战.md)。核心目标：
1. **实验线（experimental）**：在提供的最小工程 `homework/experimental/flyway-lab/` 里，亲手跑通首次迁移、触发 checksum 校验失败、复现 MySQL 迁移半成功并完整恢复、把已有表的库接入 Flyway。
2. 本章**不新增 delivered 正式代码**。把 `product-service` 的 schema 交给 Flyway 管理并把内存存储换成 MySQL，是**第 10 章"落地改造"**的交付重点。
> 下一章 **M02-10 落地改造**：`product-service` 内存存储换 MySQL（MyBatis-Plus + Flyway），测试安全网仍然全绿。这是本模块的**交付重点**，会用到本章 baseline 和第 08 章的持久层集成。
