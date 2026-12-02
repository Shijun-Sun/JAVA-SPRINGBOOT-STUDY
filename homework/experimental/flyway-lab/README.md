# Flyway 版本化迁移实验 · 实验脚手架（flyway-lab）

> **性质**：知识点实验（`homework/experimental/`），**不属于正式交付**，不阻塞任何模块推进。
> **目标**：把 M02 第 09 章的 Flyway 理论落到手上——让建表脚本从"手动执行"变成"版本化、可重放"，
> 亲手触发并读懂：首次迁移、checksum 校验失败、MySQL 上 DDL 失败不回滚、`repair`、`baseline`。
> **配套讲解**：[理论学习 · M02-09 · Flyway 版本化迁移](../../../理论学习/M02-MySQL与持久层/09-Flyway版本化迁移/学习/09-Flyway版本化迁移.md)
> **配套作业**：[作业 09 · Flyway 版本化迁移实战](../../../理论学习/M02-MySQL与持久层/09-Flyway版本化迁移/作业/09-Flyway版本化迁移实战.md)

改坏了随时重置（见第四节），不会影响 `mall` 库和 delivered 工程。

---

## 一、技术栈与结构

| 项 | 值 |
|----|----|
| Spring Boot | 4.1.0 |
| Flyway | 12.4.0（由 Boot 4.1.0 的 BOM 管理，不用写版本号） |
| 关键依赖 | `spring-boot-starter-flyway`（触发自动迁移）+ `flyway-mysql`（MySQL 支持，独立模块） |
| 命令行工具 | `flyway-maven-plugin`（`mvn flyway:info` / `validate` / `repair` / `baseline`），已在 pom 里配好连接 |
| Java | 21 |
| 数据库 | `mysql84` 容器 / 独立库 `flyway_lab`（**不是 `mall`**） |
| 应用形态 | 无 Web：启动 → Flyway 迁移 → 进程退出。要看的全在启动日志和 `flyway_schema_history` 表里 |

目录：

- `pom.xml`：starter、flyway-mysql、MySQL 驱动、flyway-maven-plugin
- `src/main/java/com/study/lab/flyway/FlywayLabApplication.java`：启动类
- `src/main/resources/application.yml`：数据源 + Flyway 配置（每项带注释）
- `src/main/resources/db/migration/V1__create_category.sql`：已提供，取自 delivered 的 `V1__create_category.sql`
- `src/main/resources/db/migration/V2__create_spu.sql`：已提供，取自 delivered 的 `V2__create_spu.sql`

---

## 二、启动前

```bash
# 1) MySQL 在不在
docker ps --filter name=mysql84
# 2) 建空库 flyway_lab（已存在则先重置，见第四节）
docker exec -i mysql84 mysql -uroot -proot123456 \
  -e "create database if not exists flyway_lab default charset utf8mb4 collate utf8mb4_0900_ai_ci"
```

## 三、运行

```bash
cd homework/experimental/flyway-lab
mvn spring-boot:run          # 启动即迁移，进程随后退出
mvn flyway:info              # 不启动应用，直接看迁移状态表
mvn flyway:validate          # 只校验，不执行
```

首次运行预期日志（节选）：

```
Successfully validated 2 migrations
Creating Schema History table `flyway_lab`.`flyway_schema_history` ...
Migrating schema `flyway_lab` to version "1 - create category"
Migrating schema `flyway_lab` to version "2 - create spu"
Successfully applied 2 migrations to schema `flyway_lab`, now at version v2
```

查看历史表：

```bash
docker exec -i mysql84 mysql -uroot -proot123456 -e \
  "use flyway_lab; select installed_rank,version,description,type,script,checksum,success from flyway_schema_history"
```

## 四、重置（改坏了、想重做某个任务时）

```bash
docker exec -i mysql84 mysql -uroot -proot123456 -e \
  "drop database if exists flyway_lab; create database flyway_lab default charset utf8mb4 collate utf8mb4_0900_ai_ci"
```

然后把 `src/main/resources/db/migration/` 里你自己加的脚本删掉，**并执行 `mvn clean`**（原因见下面的坑）。

---

## 五、已知的坑（不是你的错）

1. **删除脚本后必须 `mvn clean`**：Maven 不会清理 `target/classes` 里已经不存在的资源文件。你删掉 `V3__a.sql`、新建 `V3__b.sql`，
   `target/classes/db/migration/` 里两个都还在，Flyway 报"Found more than one migration with version 3"。这是构建缓存问题，`mvn clean` 解决。
2. **Maven 下载依赖超时**：本机访问 Maven Central 需要代理，且 Maven 只认 `settings.xml` 里的代理，不认 `https_proxy` 环境变量。
   临时方案：写一个只含 `<proxies>`（`127.0.0.1:7890`）的 settings 文件，用 `mvn -s <文件>` 指定，不改全局配置。依赖下载完后不再需要。
3. **`mvn flyway:info` 加了 `-q` 会什么都不输出**：它的结果是 INFO 级日志，`-q` 会吞掉。
4. **插件前缀 `flyway:` 能用**，是因为 pom 的 `<plugins>` 里声明了 `flyway-maven-plugin`；换到没声明的工程里，需要写全坐标。
5. 本工程只连 `flyway_lab`。任务六需要的 `flyway_legacy` 库由作业里的步骤自己建，做完记得删。
