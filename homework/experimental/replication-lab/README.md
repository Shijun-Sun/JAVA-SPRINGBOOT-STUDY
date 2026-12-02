# 主从复制与读写分离实验 · 实验脚手架（replication-lab）

> **性质**：知识点实验（`homework/experimental/`），**不属于正式交付**，不阻塞任何模块推进。
> **目标**：把 M02 第 11 章的主从复制与读写分离落到手上——亲手搭一主一从、观察复制线程和 binlog、复现复制延迟与复制中断，
> 再在一个最小 Spring Boot 应用里实现"读事务走从库、写事务走主库"。
> **配套讲解**：[理论学习 · M02-11 · 主从复制与读写分离入门](../../../理论学习/M02-MySQL与持久层/11-主从复制与读写分离入门/学习/11-主从复制与读写分离入门.md)
> **配套作业**：[作业 11 · 主从复制与读写分离实战](../../../理论学习/M02-MySQL与持久层/11-主从复制与读写分离入门/作业/11-主从复制与读写分离实战.md)

和 `mysql84`（3306，开发用的 `mall` 库）**完全隔离**：这里是两个独立容器，坏了随时销毁重建。

---

## 一、环境与结构

| 项 | 值 |
|----|----|
| MySQL | 8.4（`mysql:8.4`，本机已有该镜像），GTID 复制，binlog 格式 ROW |
| 主库 | 容器 `repl-primary`，宿主机端口 **3316**，`server_id=1`，库 `shop` |
| 从库 | 容器 `repl-replica`，宿主机端口 **3317**，`server_id=2`，设为只读 |
| 账号 | root / `root123456`（仅本机实验）；复制专用账号 `repl` / `repl123456`（只有 `REPLICATION SLAVE` 权限） |
| 应用 | Spring Boot 4.1 + JdbcTemplate，端口 **8083**（避开 8080/8081/8082） |

目录：

- `docker-compose.yml`：两个 MySQL 容器和各自的数据卷
- `scripts/setup-replication.sh`：建立复制、设置从库只读（可重复执行）
- `src/`：实验应用。**起点是"所有请求都走主库"**，读写分离是作业任务六要你做的
- `pom.xml`、`src/main/resources/application.yml`：应用配置，`lab.replica.*` 已经写好从库地址，但起点代码里没有任何地方使用它

---

## 二、启动

```bash
cd homework/experimental/replication-lab
# 1) 起两个容器（首次会初始化数据目录，需要十几秒）
docker compose up -d
# 2) 等两个都 healthy
docker ps --filter name=repl- --format '{{.Names}} {{.Status}}'
# 3) 建立复制 + 从库只读
./scripts/setup-replication.sh
# 4) 检查复制状态：Replica_IO_Running 和 Replica_SQL_Running 都应该是 Yes
docker exec -i repl-replica mysql -uroot -proot123456 -e "SHOW REPLICA STATUS\G"
```

在主库建一张实验表（脚本不建，让你亲手做一次，并看它是否自动出现在从库）：

```bash
docker exec -i repl-primary mysql -uroot -proot123456 shop -e "
CREATE TABLE item (
  id    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  name  VARCHAR(50)     NOT NULL,
  stock INT             NOT NULL DEFAULT 0,
  PRIMARY KEY (id)
) ENGINE=InnoDB;
INSERT INTO item(name, stock) VALUES ('iPhone', 10), ('小米', 20);"
docker exec -i repl-replica mysql -uroot -proot123456 shop -e "SELECT * FROM item"
```

启动应用（起点：读写都到主库）：

```bash
mvn spring-boot:run
curl -s localhost:8083/whoami/read     # 起点：{"serverId":1,...}（主库）
curl -s localhost:8083/whoami/write    # {"serverId":1,...}
curl -s -X POST "localhost:8083/items?name=demo&stock=3"
curl -s localhost:8083/items/3
```

`/whoami/*` 返回的 `serverId` 就是这次请求实际连到的 MySQL：**1 = 主库，2 = 从库**。作业任务六的验收就看它。

---

## 三、重置（改坏了、想重做某个任务时）

```bash
cd homework/experimental/replication-lab
docker compose down -v          # -v 同时删除两个数据卷，从零开始
docker compose up -d
./scripts/setup-replication.sh
# 然后重新建 item 表（见上）
```

只停不删（保留数据）：`docker compose stop`；再启动：`docker compose start`，并看下面的"已知的坑"第 2 条。

---

## 四、已知的坑（不是你的错）

1. **从库的只读开关不能写在 `docker-compose.yml` 的启动参数里**：官方镜像第一次启动要用 root 初始化库，带着 `super_read_only` 会被自己拦住，从库一直 `unhealthy`。所以只读是复制建好之后由脚本用 `SET PERSIST` 打开的（写进数据目录里的 `mysqld-auto.cnf`，容器重启后仍然有效）。
2. **Docker / 容器重启后从库复制可能卡在 `Connecting`**：从库比主库先起来时，IO 线程第一次连不上，会按默认策略等 60 秒再重试。不想等就手动重启 IO 线程：
   ```bash
   docker exec -i repl-replica mysql -uroot -proot123456 -e "STOP REPLICA IO_THREAD; START REPLICA IO_THREAD;"
   ```
3. **8.4 已经移除了旧命令**：`SHOW SLAVE STATUS`、`SHOW MASTER STATUS`、`START SLAVE`、`CHANGE MASTER TO` 在 8.4 里直接报语法错误。要用 `SHOW REPLICA STATUS`、`SHOW BINARY LOG STATUS`、`START REPLICA`、`CHANGE REPLICATION SOURCE TO`。网上大量旧教程用的是旧命令。
4. **两个容器内部端口都是 3306**，所以 `SELECT @@port` 分不出谁是谁；实验里用 `@@server_id` 区分（1=主、2=从）。
5. **复制账号的认证**：MySQL 8 默认 `caching_sha2_password`，没有 TLS 时从库要加 `GET_SOURCE_PUBLIC_KEY=1` 才能认证，脚本里已经加了。生产要用 TLS，不是这个选项。
6. 依赖下载超时：Maven 只认 `settings.xml` 里的代理，不认 `https_proxy` 环境变量，办法见 [flyway-lab README 第五节](../flyway-lab/README.md)。
7. 本工程会写**主库**的 `shop.item` 表，不碰 `mall`、不碰 `mysql84`。做完实验可以 `docker compose down -v` 全部清掉。
