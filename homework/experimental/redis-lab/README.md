# Redis 学习环境（redis-lab）

> **性质**：知识点实验环境（`homework/experimental/`），**不属于正式交付**。M03 各章共用这一个 Redis。
> 后面的章节如果需要哨兵、Cluster 之类的多实例拓扑，会在本目录下**另加** compose 文件，不改这个。
> **配套讲解**：[理论学习 · M03 · Redis 与缓存架构](../../../理论学习/M03-Redis与缓存架构/README.md)

---

## 一、环境

| 项 | 值 |
|----|----|
| 镜像 | `redis:8.12`（Docker Hub 官方镜像，2026-11 核实：Redis 8 系列最新为 8.12，7.x 最后一个版本是 7.4.12） |
| 容器名 | **`redis-study`**（本机另有一个叫 `redis` 的容器，是 Harbor 自带的 Valkey，**不要动它**） |
| 端口 | 宿主机 `6379` → 容器 `6379` |
| 密码 | `redis123456`（仅限本机实验） |
| 持久化 | 保持镜像默认（RDB 默认规则，AOF 关闭），第 04 章专门讲 |
| 数据卷 | `redis-lab_redis-data` |

## 二、使用

```bash
cd homework/experimental/redis-lab
docker compose up -d                       # 启动
docker ps --filter name=redis-study        # 看状态，应为 healthy

# 进入命令行（本机没有装 redis-cli，用容器里的）
docker exec -it redis-study redis-cli -a redis123456 --no-auth-warning
# 或者单条命令
docker exec -i redis-study redis-cli -a redis123456 --no-auth-warning PING
```

常用：

```bash
docker exec -i redis-study redis-cli -a redis123456 --no-auth-warning INFO server | head
docker exec -i redis-study redis-cli -a redis123456 --no-auth-warning FLUSHALL   # 清空全部数据（仅限实验环境！）
docker compose down                        # 停止并删除容器（数据卷还在）
docker compose down -v                     # 连数据卷一起删，彻底重来
```

## 三、已知的坑

1. **容器里没有 `pkill`/`ps`**：想结束你在容器里启动的后台 `redis-cli`，用 Redis 自己的命令：`CLIENT KILL TYPE normal SKIPME yes`（踢掉除自己外的所有普通连接）。
2. **`--no-auth-warning`** 只是让命令行别每次提醒"密码写在命令行上不安全"，本机实验可以接受，**生产绝对不要这样用**。
3. **`FLUSHALL` 会清掉整个实例的所有库**。实验用得很多，所以这个 Redis 里不要放任何你想留的东西。
4. Docker Desktop 重启后容器不会自动起来，先 `docker start redis-study`。
5. 拉取 Docker Hub 镜像需要代理，且要在 Docker Desktop 的 Proxies 里单独配（它不读 shell 环境变量）。本机 `redis:8.12` 已拉取。
