# 持久层集成实验 · 实验脚手架（persistence-lab）

> **性质**：知识点实验 / 框架集成（`homework/experimental/`），**不属于正式交付**，不阻塞任何模块推进。
> **目标**：把 M02 第 08 章的持久层理论落到手上——在 Spring Boot 4 里集成 **MyBatis-Plus**，
> 连上 `mysql84`，对商品域 `spu` 表跑通 **CRUD + 条件查询 + 物理分页 + 乐观锁**，并**看见每条 SQL**。
> **配套讲解**：[理论学习 · M02-08 · 持久层选型与集成](../../../理论学习/M02-MySQL与持久层/08-持久层选型与集成/学习/08-持久层选型与集成.md)
> **配套作业**：[作业 08 · 持久层集成实战](../../../理论学习/M02-MySQL与持久层/08-持久层选型与集成/作业/08-持久层选型与集成实战.md)

这是**本模块第一次让 Java 代码真正读写 MySQL**（前面 01~07 都在裸 SQL 层）。改坏了 `git checkout` 还原。

---

## 一、技术栈与结构

| 项 | 值 |
|----|----|
| Spring Boot | 4.1.0 |
| MyBatis-Plus | 3.5.17（`mybatis-plus-spring-boot4-starter`，Boot 4 专用） |
| 分页依赖 | `mybatis-plus-jsqlparser`（3.5.9 起 jsqlparser 解耦，分页必需） |
| Java | 21（目标版本） |
| 端口 | `8082`（避开 product-service 8080、hikari-pool-lab 8081） |
| 数据库 | `mysql84` 容器 / 库 `mall` / 表 `spu`（结构见 delivered/product-service/src/main/resources/db/migration/V2__create_spu.sql） |

```
persistence-lab/
├── pom.xml                         # Boot4 专用 starter + jsqlparser + mysql 驱动
└── src/main/
    ├── java/com/study/lab/persistence/
    │   ├── PersistenceLabApplication.java   # @MapperScan 扫描 mapper 包
    │   ├── entity/Spu.java                   # @TableName/@TableId/@Version 映射 spu 表
    │   ├── mapper/SpuMapper.java             # extends BaseMapper<Spu>，白得 CRUD
    │   ├── config/MybatisPlusConfig.java     # 分页 + 乐观锁拦截器
    │   └── controller/SpuController.java     # CRUD/分页/乐观锁端点
    └── resources/application.yml             # 数据源 + HikariCP + SQL 日志
```

---

## 二、启动前：准备数据

```bash
# 1) 确认 MySQL 在
docker ps --filter name=mysql84

# 2) 灌基础种子数据（category 6 / spu 7 / sku 9）
cd <仓库根目录>
docker exec -i mysql84 mysql -uroot -proot123456 --default-character-set=utf8mb4 mall \
  < homework/experimental/sql-practice-lab/seed/seed-basic.sql
```

## 三、启动

```bash
cd homework/experimental/persistence-lab
mvn spring-boot:run          # 看到 Started PersistenceLabApplication 即就绪（端口 8082）
```

---

## 四、端点速查

| 端点 | 演示的 MP 能力 |
|------|---------------|
| `GET /spu/{id}` | `selectById` 免写 SQL |
| `GET /spu/page?categoryId=3&status=1&page=1&size=5` | `LambdaQueryWrapper` 拼条件 + `selectPage` 物理分页（自动补 count） |
| `POST /spu?...`（name/brand/categoryId） | `insert` 免写 SQL，自增 id 回填，DB 默认值兜底 status/created_at/version |
| `PUT /spu/{id}?name=&version=` | `@Version` 乐观锁更新：version 匹配才成功，否则冲突（affected=0） |
| `DELETE /spu/{id}` | `deleteById` |

> ⚠️ 用 curl 传中文参数要 **URL 编码**，否则 Tomcat 报 400（不是应用 bug）。用 `curl -G --data-urlencode "name=测试商品"` 最省事。

## 五、冒烟自测（已验证跑通）

```bash
# 查
curl -s "http://localhost:8082/spu/1"
# 分页（categoryId=3 有 3 条，size=2 → total=3 pages=2）
curl -s "http://localhost:8082/spu/page?categoryId=3&status=1&page=1&size=2"
# 新增（中文 URL 编码）
curl -s -G "http://localhost:8082/spu" --data-urlencode "name=测试商品" --data-urlencode "brand=TestBrand" --data-urlencode "categoryId=3" -X POST
# 乐观锁：先看 spu/2 的 version，用它更新成功；再用旧 version 更新 → affected=0 冲突
curl -s -G "http://localhost:8082/spu/2" --data-urlencode "name=改名" --data-urlencode "version=1" -X PUT
curl -s -G "http://localhost:8082/spu/2" --data-urlencode "name=再改" --data-urlencode "version=1" -X PUT
```

## 六、看见每条 SQL

`application.yml` 里开了 `log-impl: StdOutImpl`，控制台会打印 MP 生成/执行的真实 SQL，例如乐观锁更新：

```
==>  Preparing: UPDATE spu SET name=?, version=? WHERE id=? AND version=?
==> Parameters: 改名(String), 2(Long), 2(Long), 1(Long)
<==    Updates: 1        # 版本匹配 → 成功；冲突时这里是 0
```

**盯着这些 SQL 看**：分页是不是真的 `LIMIT`、乐观锁 WHERE 带没带 version、条件查询走没走索引（配 03/04 章的 EXPLAIN）——这是"用了框架仍要管 SQL"的实感。

---

## 七、恢复干净数据

实验改动了 `spu`（改名、加行、version 变化）后想复位：重跑第二节的 `seed-basic.sql`（它会先 TRUNCATE 再灌）。

---

## 八、答案政策

按仓库教学规则，本实验默认**只给可运行环境 + 任务 + 验收方式，不直接给"完整改造答案"**（比如逻辑删除/自动填充的完整实现留给你写）。

- 想让我**批改**你的集成/观察：贴上代码 + SQL 日志，说 `Review 作业 08`，默认不直接给答案。
- 想**直接要参考答案**：明确说 `直接给标准答案 作业08-任务N`，我再给（你主动触发的例外）。

> 观察记录建议放 `observations/`（自建目录）。实验代码留还是删由你决定；**不要**把这个 lab 迁进 delivered——product-service 的落地改造是第 10 章单独做。
