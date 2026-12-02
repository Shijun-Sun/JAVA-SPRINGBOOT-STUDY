# 作业 09 · Flyway 版本化迁移实战
> **对应讲义**：[M02-09 · Flyway 版本化迁移](../学习/09-Flyway版本化迁移.md)
> **预计耗时**：3～4 小时（任务四、六要真实触发故障并恢复，别赶）
> **难度**：中等（会写简单的建表/加列 SQL，会读启动日志）
> **Review 模式**：默认"只指出错误，不直接给答案"
> **本章作业性质说明（重要）**
> 本章是**迁移机制观察 + 故障恢复训练**，落 `homework/experimental/`：
> - 已为你准备好最小可运行实验工程 **`homework/experimental/flyway-lab/`**（Spring Boot 4.1 + Flyway 12.4.0，连 `mysql84` 的独立库 `flyway_lab`，已验证首次迁移成功）。
> - 本章**不新增 delivered 正式代码**。把 `product-service` 的 schema 正式交给 Flyway 管理（把 `delivered/.../docs/db/` 里的 DDL 变成 `db/migration` 脚本，并接入 MyBatis-Plus）是**第 10 章"落地改造"**的交付重点；本章先在独立库里把机制摸透，避免第 10 章在 `mall` 库上试错。
> - **不碰 `mall` 库**：所有操作在 `flyway_lab` 和任务六自建的 `flyway_legacy` 里。
> - 核心手段：**改脚本 → 启动 → 读日志 → 查 `flyway_schema_history` → 查 `mvn flyway:info`**。
---
## 一、前置：把 lab 跑起来
### 1.1 准备 + 首次迁移
```bash
# 1) MySQL 在不在
docker ps --filter name=mysql84
# 2) 建空库（已存在先按 lab README 第四节重置）
docker exec -i mysql84 mysql -uroot -proot123456 \
  -e "create database if not exists flyway_lab default charset utf8mb4 collate utf8mb4_0900_ai_ci"
# 3) 启动：启动即迁移，进程随后退出
cd homework/experimental/flyway-lab
mvn spring-boot:run
```
依赖下载超时、`mvn clean` 的必要性等已知问题，先读 [lab README](../../../../homework/experimental/flyway-lab/README.md) 第五节。
### 1.2 每题要记录什么
> 落位：`homework/experimental/flyway-lab/observations/`（自建目录），每题贴**你写的脚本/命令 + 日志或查询结果的原文 + 一句结论**。
> - 性质：知识点实验（迁移机制观察 + 故障恢复）
> - 实现位置：`homework/experimental/flyway-lab/`
> - 前置交付：无需新增 delivered；复用 `mysql84` + delivered 的 `db/migration/V*.sql` 作为参考
> - 是否阻塞推进：否（但"checksum、失败恢复、baseline"是第 10 章落地改造的地基）
> ⚠ 每个任务开始前建议按 lab README 第四节**重置 `flyway_lab`**，并删除你上一题加的脚本、执行 `mvn clean`，避免状态互相污染。
---
## 二、观察线：触发并读懂机制（必做）
> 每题都盯着两个地方：**启动日志**里 `DbMigrate` / `Validate failed` 的原文，以及 **`flyway_schema_history`** 表的内容。
### 任务一：首次迁移 + 读懂历史表 ⭐
> 级别：必做 / 阻塞：否 / 验证：贴出日志和历史表查询结果
```bash
docker exec -i mysql84 mysql -uroot -proot123456 -e \
  "use flyway_lab; show tables; select installed_rank,version,description,type,script,checksum,success from flyway_schema_history"
mvn flyway:info
```
**验收**：
- 贴出首次迁移日志里 `Creating Schema History table`、`Migrating schema ... to version` 的原文，说明 Flyway **自己做了哪一件你没写脚本的事**；
- `show tables` 比你写的两个脚本多了哪张表？它的作用是什么？
- 历史表每行的 `checksum` 是什么、从哪来？`mvn flyway:info` 的 `State` 列此时是什么？
- **再启动一次应用**，日志里发生了什么变化？（提示：看 `Successfully validated` 和 `Schema ... is up to date`）为什么第二次不再执行 V1、V2？
### 任务二：checksum 校验失败 ⭐⭐
> 级别：必做 / 阻塞：否 / 验证：复现报错并按正确方式处理
1. 在**已执行**的 `V1__create_category.sql` 末尾加一行 SQL 注释，保存。
2. 启动应用，贴出报错原文。
3. 执行 `mvn flyway:validate`，对比两处输出。
4. 想办法恢复，并让下一次启动成功。
**验收**：
- 贴出错误里的 `Applied to database` 和 `Resolved locally` 两个数值，说明它们各自从哪来；
- 为什么"只加了一行注释"也报错？Flyway 为什么要这么严格？（讲义 2.3）
- **恢复方式有两种**：还原文件，或 `mvn flyway:repair`。分别在什么情况下才是对的？为什么说"报错就 repair"是危险习惯？你这次选哪种、依据是什么？
- 如果这个库已经是线上库，而 V1 在团队里另有人也改过了，你的处理流程应该是什么？
### 任务三（接任务二后做）：当"V2 里的索引建错了"——只增不改的实操 ⭐
> 级别：必做 / 阻塞：否 / 验证：库结构变了，V2 文件一个字没动
假设你发现已执行的 V2 里，`spu` 表的 `idx_category_status_created` 索引顺序不对，想把它改为 `(category_id, created_at)`（仅为练习，不代表真的该这样改）。
- 写一个新脚本完成它，**不修改 V2 文件**；
- 用 `information_schema.statistics` 或 `show index from spu` 验证结果；
- **验收**：贴出你的脚本、验证结果和 `mvn flyway:info`；说明为什么新建库（从零执行 V1→V…）和老库最终的索引结构会一致。
---
## 三、动手线：自己写迁移脚本（必做，不给答案）
> 这部分要你**自己写 SQL**，不给完整答案。写完贴脚本 + 日志 + 查询结果请求 Review。
### 任务四：补全商品域迁移（V3 起）⭐⭐
> 级别：必做 / 阻塞：否 / 验证：`flyway:info` 全部 Success，库结构符合要求
基于 `V1`/`V2`，继续写**3 个**独立迁移脚本，每个脚本只做一件事：
| 脚本 | 内容 | 参考 |
|------|------|------|
| `V3__create_sku.sql` | 建 `sku` 表（含 `idx_spu_id`、`uk_sku_code`） | `delivered/product-service/src/main/resources/db/migration/V3__create_sku.sql` |
| `V4__add_spu_subtitle.sql` | 给 `spu` 加副标题列：`subtitle`，`VARCHAR(200)`，可空，带 `COMMENT` | 自己写 `ALTER TABLE ... ADD COLUMN ...` |
| `V5__seed_top_categories.sql` | 向 `category` 插入 3 条一级分类（`parent_id=0`，名称自拟，不要用真实人名） | 自己写 `INSERT` |
**要求 / 验收**：
- 版本号、描述用规范命名（两个下划线！）；
- **V4（DDL）和 V5（DML）为什么要分成两个脚本？** 用讲义第四节解释；
- 启动成功后用 `show create table sku`、`show index from sku`、`describe spu` 验证；
- 把 `flyway_lab` **整库重置后**重新启动，验证能一次从 V1 执行到 V5（"可重放"是版本化迁移的核心价值）；
- 贴出 `mvn flyway:info` 5 行全 Success 的输出。
> SQL 提示（SQL 基础是你的薄弱项，所以这里讲细一点，但不给成品）：
> - `ALTER TABLE <表> ADD COLUMN <列名> <类型> [NULL|NOT NULL] [DEFAULT ...] COMMENT '...'`：`ADD COLUMN` 是加列的子句；可空列不写 `NOT NULL` 即可；`COMMENT` 写在类型/默认值之后；
> - `INSERT INTO <表> (<列1>, <列2>, ...) VALUES (...), (...), (...)`：一条语句写多行值，比写 3 条 `INSERT` 更利于"一个脚本一件事"；没列出的列走表上定义的默认值；
> - 常见坑：列名别用反引号漏写、中文值要在 UTF-8 下保存、`created_by` 等 NOT NULL 但有默认值的列可以不写。
### 任务五：制造并恢复一次"半成功" ⭐⭐⭐（本章最重要）
> 级别：必做 / 阻塞：否 / 验证：完整走完恢复流程并贴每一步证据
1. 在任务四完成的基础上，写一个**故意会失败**的 `V6__broken_demo.sql`，里面**至少两条语句**：第 1 句是正确的 DDL（建一张临时表），第 2 句是语法错误（比如列类型写成一个不存在的类型）；
2. 启动应用，让它失败。贴出：失败日志（`SQL State`、`Message`、`Location`）、`show tables`、`flyway_schema_history` 里 V6 那一行、`mvn flyway:info`；
3. **不要动脚本，直接再启动一次**，贴出报错，说明为什么起不来；
4. 按讲义 4.3 的流程**完整恢复**（看现场 → 手动清残留 → `flyway:repair` → 修脚本 → 重启），每一步贴命令和结果；
5. 最终库里的结构正确，没有残留的临时表，历史表里 V6 是 `success=1`。
**验收**：
- 第 2 步的 `show tables` 里是否有第 1 句建的临时表？这说明 MySQL 的 DDL 有什么特性？和 05 章讲的 `ROLLBACK` 有什么关系？
- 第 3 步报的是什么错？是哪个检查拦住的？
- `flyway:repair` 到底做了什么、**没做什么**？（提示：它有没有帮你清理临时表？）
- 为什么恢复时可以直接改 V6 脚本，而任务二里不能改 V1？（讲义 4.3 第 4 步）
- 怎样写脚本才能让"半成功"的现场尽量简单？（讲义 4.4）
- 做完后把 V6 换成一个**有意义的**脚本，或直接删掉它并重置库、`mvn clean`，别把故障脚本留着。
### 任务六：把已有表的库接入 Flyway（baseline）⭐⭐
> 级别：必做 / 阻塞：否 / 验证：历史表里出现 BASELINE 记录，且新脚本能接着执行
**场景**：模拟第 10 章的 `mall`——库里**已经有表，没有历史表**。用独立库，不碰 `mall`：
```bash
# 建一个"遗留库"，手动灌入 category、spu 两张表（模拟线上手动建好的）
docker exec -i mysql84 mysql -uroot -proot123456 -e \
  "drop database if exists flyway_legacy; create database flyway_legacy default charset utf8mb4"
cd homework/delivered/product-service/src/main/resources/db/migration
docker exec -i mysql84 mysql -uroot -proot123456 flyway_legacy < V1__create_category.sql
docker exec -i mysql84 mysql -uroot -proot123456 flyway_legacy < V2__create_spu.sql
```
数据源通过启动参数改成 `flyway_legacy`：
```bash
cd homework/experimental/flyway-lab
mvn spring-boot:run -Dspring-boot.run.arguments="--spring.datasource.url=jdbc:mysql://localhost:3306/flyway_legacy?useSSL=false&allowPublicKeyRetrieval=true"
```
依次做：
1. **默认配置直接启动**，贴报错，解释 Flyway 为什么拒绝；
2. 先**核对**遗留库的结构和 V1、V2 的结果一致（`show create table`、`show index`）——这是 baseline 的前提；
3. 加上 `--spring.flyway.baseline-on-migrate=true --spring.flyway.baseline-version=2`（参数追加在 `arguments` 里，空格分隔）启动，贴出日志和历史表；
4. 在 lab 里再加一个 `V3__...`（任务四的任一脚本即可），**重新启动**，观察哪些脚本被执行、哪些被跳过。
**验收**：
- 历史表里 V1、V2 对应的是什么？有没有被**执行**？（看 `type` 列）
- **如果基线打在版本 2，但遗留库其实缺了 V2 里的一个索引，会发生什么？Flyway 能发现吗？**（讲义 5.3）为什么说"基线脚本要能从零重建"？
- 为什么 `baseline-on-migrate` 应该是接入阶段的临时开关？接入完成后该怎么做？
- 这个操作对应第 10 章的哪一步？你打算把 `mall` 库的基线版本定在哪？（先想，第 10 章再落地）
- 做完 `drop database flyway_legacy`，别留着。
---
## 四、进阶线（选做）
### 任务七：可重复迁移 `R__`  ⭐
> 级别：进阶 / 阻塞：否 / 验证：改内容后能看到再次执行
在任务四基础上加 `R__v_spu_onsale.sql`：`CREATE OR REPLACE VIEW v_spu_onsale AS ...`，内容是"上架（`status=1`）的 SPU 的 id、name、brand"。
- 启动后查历史表，`version` 列是什么？
- 修改视图内容（比如多选一列）再启动，历史表有什么变化？
- 把脚本里的 `CREATE OR REPLACE VIEW` 改成 `CREATE VIEW`，再改一次内容、启动，会发生什么？这说明 `R__` 脚本有什么要求？
- **验收**：贴三次启动的日志和历史表，说明 `R__` 与 `V` 的执行规则差异。
### 任务八：out-of-order ⭐⭐
> 级别：进阶 / 阻塞：否 / 验证：复现 Ignored 状态并对比放行后的结果
1. 库已执行到 V5 之后，加一个**版本号更小**的脚本（例如 V4 缺了、先建 V6 并执行，再补 `V5_5`——自行设计，核心是"库当前版本 > 新脚本版本"）；
2. 启动，贴出报错和 `mvn flyway:info` 里该脚本的 `State`；
3. 加 `--spring.flyway.out-of-order=true` 再启动，贴出结果和历史表顺序。
**验收**：说明默认拒绝的理由（讲义 6.2），以及"团队两个人同时开分支都想用 V6"该怎么约定版本号策略来避免它。
---
## 五、分析题（必做，纯推理）
### 任务九：迁移的发布风险 ⭐⭐
不写代码，用讲义第六、七节回答：
1. 滚动发布时新旧两个版本的应用同时在线，一条 `ALTER TABLE spu CHANGE name title ...`（改列名）的迁移会造成什么故障？画出时间线（新实例启动 → 迁移执行 → 老实例收到请求）。
2. 把"把 `spu.name` 列改名为 `spu.title`"拆成**至少 3 次发布**，每次发布的迁移脚本和应用代码各做什么？每一步为什么对"上一个版本的应用"是兼容的？
3. 同一个项目里，团队用 JPA 的同事说"我用 `ddl-auto=update`，不用写迁移脚本更省事"。你怎么反驳？至少说三条工程理由。
4. 3 个应用实例同时启动，Flyway 怎么避免同时迁移？这个结论你是怎么确认的（实测还是读文档/实现）？有没有可能出问题？

### 任务十：大表与回滚（挑战，面试级）
1. `spu` 表有 5000 万行，要加一个可空列和一个新的联合索引。两个操作的风险一样吗？分别可能锁多久、阻塞什么？上线前你要做哪几步预演？（提示：讲义 7.2，查 MySQL 8.4 在线 DDL 文档核实，**不要凭印象**）
2. 迁移上线后发现 V9 加的索引导致某条核心查询变慢，你**不能回滚**，该怎么办？"向前修复"在这个场景里具体是什么操作？
3. 一次迁移里既要 `ALTER TABLE` 又要 `UPDATE` 回填 5000 万行数据，为什么必须拆开？回填数据本身有什么风险（锁、主从延迟、undo log）？怎么分批做？
---
## 六、提交检查清单
### 知识点实验（experimental/flyway-lab/observations/）
- [ ] 任务一：首次迁移 + 读懂历史表 ⭐
- [ ] 任务二：checksum 校验失败，复现、处理、解释 ⭐⭐
- [ ] 任务三：只增不改——新脚本修正 V2 的索引 ⭐
- [ ] 任务四：V3~V5 三个脚本，重置库后可一次重放 ⭐⭐
- [ ] 任务五：制造并完整恢复一次半成功（每步有证据）⭐⭐⭐
- [ ] 任务六：baseline 接入已有表的库 ⭐⭐
- [ ]（进阶）任务七：可重复迁移 `R__`
- [ ]（进阶）任务八：out-of-order
- [ ] 任务九：迁移的发布风险（含 expand/contract 拆分）
- [ ]（挑战）任务十：大表 DDL 与"只能向前修复"
> 每题都要贴**脚本/命令 + 日志与查询结果原文**，不能只写结论。做完把 `flyway_lab` 重置到干净状态，删掉 `flyway_legacy`。
---
## 七、交付说明（完成后填写）
```markdown
完成时间：
环境：flyway-lab + Flyway 12.4.0 + Spring Boot 4.1.0 + mysql84 / 库 flyway_lab、flyway_legacy
完成任务：观察 1-3；动手 4-6；进阶 7/8：做/未做；分析 9；挑战 10：做/未做
### 观察线
- 首次迁移：Flyway 自己建了 flyway_schema_history，checksum 来自……
- checksum 失败：报错原文……；我的处理：还原/repair，因为……
- 只增不改：新脚本……；新老库结构一致因为……
### 动手线
- V3~V5：脚本……；DDL/DML 分开因为……；整库重置重放 ✔/✘
- 半成功恢复：残留表……；repair 做了……没做……；恢复步骤证据……
- baseline：历史表 BASELINE 行……；基线版本核对方式……
### 分析
- 发布风险：改列名的时间线……；三次发布拆分……；反驳 ddl-auto 的三条理由……
遇到的问题：
尚未完成 / 需 review 的部分：
```
---
## 八、提交后如何请求 Review
完成后直接说：
> Review 作业 09（M02），只指出错误，不直接给答案。
我会按固定格式检查：结论、错误清单（定位到你写错的脚本命名、违反"只增不改"的修法、一个脚本塞多件事、baseline 前提没核对、恢复流程漏了哪一步）、改进建议、架构视角（迁移与发布的先后、向后兼容、大表变更、多实例并发）、可选优化、下一步。
> 本章 Review 会特别盯：**有没有改过已执行的脚本、失败恢复流程是否完整且有证据、baseline 前提是否核对、脚本是否"一个只做一件事"**——这四点决定了第 10 章把 `mall` 库交给 Flyway 管理时会不会出事故。
