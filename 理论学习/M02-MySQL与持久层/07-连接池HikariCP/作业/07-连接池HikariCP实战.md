# 作业 07 · 连接池 HikariCP 实战

> **对应讲义**：[M02-07 · 连接池 HikariCP：原理与参数调优](../学习/07-连接池HikariCP.md)
> **预计耗时**：3～4 小时（跑起来 + 调参对比 + 复现超时，动手为主）
> **难度**：中等（会看 Actuator 指标、会发并发请求即可）
> **Review 模式**：默认"只指出错误，不直接给答案"

> **本章作业性质说明（重要）**
> 本章是**连接池机制观察 + 参数调优训练**，几乎全部是**知识点实验 / 分析**，落 `homework/experimental/`：
> - 已为你准备好最小可运行实验工程 **`homework/experimental/hikari-pool-lab/`**（Spring Boot 4.1 + JDBC + Actuator，连 `mysql84`），你不用从零搭工程。
> - 本章**不新增 delivered 正式代码**。连接池真正配进 `product-service` 是第 08 章（持久层集成）+ 第 10 章（落地改造）的事；本章先在独立 lab 里把池"跑起来、看出来、压出来"。
> - 复用 03/04/05/06 章已起好的 Docker MySQL：容器 `mysql84`、库 `mall`（`/slow`、`/ping` 只用 `SELECT 1`/`SELECT SLEEP()`，不依赖任何业务表）。
> - 核心手段：**改 `application.yml` 的 hikari 参数 + 并发打 `/slow` 端点 + 看 `/actuator/metrics/hikaricp.*` 指标**。

---

## 一、前置：启动实验工程

### 1.1 确认 MySQL 在

```bash
docker ps --filter name=mysql84          # 看到 Up 即可
# 没有就按 sql-practice-lab/README.md 末尾的 docker run 重建
```

### 1.2 启动 lab（端口 8081，避开 product-service 的 8080）

```bash
cd homework/experimental/hikari-pool-lab
mvn spring-boot:run
```

> 工程已配好连 `mysql84`（`localhost:3306` / `root` / `root123456` / 库 `mall`）。首次会下依赖，稍等。看到 `Started HikariPoolLabApplication` 即就绪。

### 1.3 冒烟自检

```bash
curl -s http://localhost:8081/ping          # 期望 {"db":"up",...} → 连上了
curl -s http://localhost:8081/actuator/health   # 期望 status=UP、db=UP
```

`/ping` 返回 `db":"up"` 说明连接池连上 MySQL 了。返回 500 先看控制台日志：多半是容器没起、或改坏了 `url`/账号。

### 1.4 两个端点的作用

| 端点 | 作用 |
|------|------|
| `GET /ping` | 借一条连接跑 `SELECT 1` 立刻归还——连通性自检 |
| `GET /slow?seconds=N` | 借一条连接跑 `SELECT SLEEP(N)`，**把连接占住 N 秒**再还——用它模拟"慢 SQL / 长事务占连接"，制造池耗尽 |

### 1.5 每题要记录什么

> 落位：`homework/experimental/hikari-pool-lab/observations/`（自建目录），建议每个任务一个 `.md`，贴**改了哪个参数 + 发的请求 + `/actuator/metrics/hikaricp.*` 的真实数值 + 一句结论**。
> - 性质：知识点实验（连接池机制观察 / 参数调优）
> - 实现位置：`homework/experimental/hikari-pool-lab/`
> - 前置交付：无需新增 delivered；复用 `mysql84`
> - 是否阻塞推进：否（但"看懂 active/pending/timeout、算得出池大小、知道 maxLifetime 的坑"是第 08/10 章连接池落地和线上排查的地基）

### 1.6 查连接池指标的标准命令（存一份，每题都用）

```bash
# 总连接 / 在用 / 空闲 / 排队等待 / 借连接超时次数
for m in connections connections.active connections.idle connections.pending connections.timeout; do
  printf "%-28s " "hikaricp.$m"
  curl -s "http://localhost:8081/actuator/metrics/hikaricp.$m" \
    | python3 -c "import sys,json;print(json.load(sys.stdin)['measurements'][0]['value'])"
done
```

> 图形化更直观：也可以在浏览器直接开 `http://localhost:8081/actuator/metrics/hikaricp.connections.pending` 看 JSON。

---

## 二、观察线（必做，落 experimental）

> 约定：改 `application.yml` 里 `spring.datasource.hikari.*` 后**要重启** `mvn spring-boot:run` 才生效。每题记录"改了什么 + 指标数值 + 结论"。

### 任务一：看见连接池（正常态基线）

> 级别：必做 / 阻塞：否 / 验证：能读出 active/idle/total 三个数并解释

保持脚手架默认（`maximum-pool-size: 2`、`minimum-idle: 2`）。启动后**先不发请求**，跑一次 1.6 的指标命令，记录 `connections`（总数）、`active`、`idle`。然后 `curl http://localhost:8081/ping` 几次，再看一次。

**验收**：
- 静止时 `connections`、`idle` 各是多少？为什么 `idle=2`、`active=0`？（对照讲义"固定大小池 minIdle=maxPool"）
- 说明为什么 `/ping` 打完 `active` 又回到 0（连接用完就还池）。

### 任务二：复现池耗尽 + connectionTimeout（本章最重要的实验）⭐⭐

> 级别：必做 / 阻塞：否 / 验证：能看到 `pending>0` 且部分请求超时、`connections.timeout` 增长

保持 `maximum-pool-size: 2`，把 `connection-timeout` 设小些（脚手架已给 `5000`=5s，方便快速看到超时）。**并发发 4 个 `/slow?seconds=8`**（4 > 池容量 2）：

```bash
for i in 1 2 3 4; do
  ( curl -s -w "req$i -> HTTP %{http_code} in %{time_total}s\n" -o /dev/null \
      "http://localhost:8081/slow?seconds=8" & )
done
# 发出后 2~3 秒内立刻查指标（连接正被占着、有请求在排队）
sleep 3
curl -s "http://localhost:8081/actuator/metrics/hikaricp.connections.active"  | python3 -c "import sys,json;print('active ',json.load(sys.stdin)['measurements'][0]['value'])"
curl -s "http://localhost:8081/actuator/metrics/hikaricp.connections.pending" | python3 -c "import sys,json;print('pending',json.load(sys.stdin)['measurements'][0]['value'])"
```

**你应当看到**：`active=2`（池打满）、`pending=2`（2 个请求在排队）；几秒后 2 个请求返回 `HTTP 200`（等到了连接、约 8s），另外 2 个返回 `HTTP 500`（等约 5s 后 `connection-timeout` 超时）。事后 `hikaricp.connections.timeout` 计数增加。

**验收**：
- 贴出 4 个请求的 HTTP 码和耗时，指出哪些 200、哪些 500，各自耗时约几秒，为什么是 5s 那两个失败（`connection-timeout`）；
- 贴出 `active`/`pending`/`timeout` 的数值变化；
- 用讲义第二节"池满排队 + `connectionTimeout`"解释整个过程。看服务端日志里那条 `Connection is not available, request timed out` 长什么样。

### 任务三：调大池再对比 ⭐

> 级别：必做 / 阻塞：否 / 验证：同样并发下不再超时，并能说出"是不是就该一直调大"

把 `maximum-pool-size` 和 `minimum-idle` 都改成 `5`，重启，重复任务二的 4 并发 `/slow?seconds=8`。

**验收**：
- 这次 4 个请求都 200 吗？`pending` 还大于 0 吗？为什么？
- **关键追问（架构视角）**：既然调大池就不超时了，那是不是池越大越好？结合讲义第五节回答——什么时候"调大池"是对的、什么时候它只是**把压力转嫁给数据库**？如果这 4 个 `/slow` 背后是**没走索引的慢 SQL**，你会先调池还是先治 SQL？

### 任务四：maxLifetime 与数据库 wait_timeout 的坑（分析为主，可选实测）⭐

> 级别：必做（分析）/ 进阶（实测）/ 阻塞：否

先查 MySQL 侧的空闲连接上限：

```bash
docker exec mysql84 mysql -uroot -proot123456 -e "SHOW VARIABLES LIKE 'wait_timeout'; SHOW VARIABLES LIKE 'max_connections';"
```

**验收（分析）**：
- 记录 `wait_timeout`、`max_connections` 的值；
- 用讲义第七节解释：如果连接池的 `max-lifetime` **比** DB 的 `wait_timeout` **长**会发生什么故障？报什么错？为什么推荐 `max-lifetime` 比 `wait_timeout` **短几秒**？
- **每实例乘法**：`max_connections` 若是 151，你的服务部署 10 个实例、每实例池设 20，会不会打爆 DB？算给我看。

> （进阶实测，选做）把 MySQL 的 `wait_timeout` 临时调很小复现"借到死连接"较麻烦且影响其它 lab，**默认只做分析**。想实测的话在**单独的临时容器**里做，别动 `mysql84`。

### 任务五：连接泄漏检测（观察 leakDetectionThreshold）⭐

> 级别：进阶 / 阻塞：否 / 验证：日志出现连接持有超阈值的告警

打开脚手架 `application.yml` 里注释掉的这行，设成 `2000`（2 秒）后重启：

```yaml
      leak-detection-threshold: 2000
```

然后打一个**持有超过 2 秒**的请求：`curl "http://localhost:8081/slow?seconds=5"`。

**验收**：
- 观察服务端日志，会出现一条"连接被某线程持有超过 2000ms、疑似泄漏"的告警（带调用栈），随后连接正常归还时还会有一条"之前疑似泄漏的连接其实归还了"的说明；
- 说明这里其实**不是真泄漏**（`/slow` 最终还了连接），只是持有时间超过了阈值触发告警。真正的连接泄漏是什么？（借了不还）`leakDetectionThreshold` 帮你抓的是什么——**是谁、在哪行代码、把连接占了这么久**。做完把这行改回注释/0，避免正常慢请求刷告警。

---

## 三、分析题（必做，纯推理）

### 任务六：池大小怎么定 ⭐

不实操，用讲义第五节的公式和原理回答：

1. 一台 **8 核**（不含超线程）、数据基本全在内存缓存的数据库，用经验公式 `(核数×2)+有效磁盘数` 估个池大小起点，写出算式；
2. 为什么这个值只是"起点"不是"标准答案"？要靠什么最终定？
3. 某方法里一个线程会**同时**握住 3 条连接来干活，最多 8 个这样的线程并发。用防死锁公式 `Tn×(Cm−1)+1` 算出"至少要多大池才不会池锁死"，并说明为什么更好的办法是改应用而不是加大池。

### 任务七：一次"连接池打满"事故排查（挑战，面试级）

线上现象：某接口大面积超时，日志刷 `Connection is not available, request timed out after 30000ms`。你打开监控看到：`hikaricp.connections.active` 长期贴着上限、`hikaricp.connections.pending` 持续几十、`hikaricp.connections.timeout` 一直在涨。

**用本章 + 前几章知识回答**（写清推理链）：
1. 这些指标组合说明了什么？连接都去哪了？
2. 列出**至少三种**可能的根因（分别对应：慢 SQL、长事务/忘提交、连接泄漏、池确实偏小），各自会怎么在指标或日志上体现？
3. 你的排查顺序是什么？为什么**不应该**第一反应就是把 `maximum-pool-size` 从 20 调到 200？
4. 结合 04/05/06 章：慢 SQL、长事务、锁等待分别是怎么"占住连接"的？

---

## 四、提交检查清单

### 知识点实验（experimental/hikari-pool-lab/observations/）

- [ ] 任务一：看见连接池，读出 active/idle/total 并解释固定大小池
- [ ] 任务二：复现池耗尽 + `connectionTimeout` 超时（贴 HTTP 码/耗时 + active/pending/timeout）⭐⭐
- [ ] 任务三：调大池对比 + "是不是越大越好"的架构回答 ⭐
- [ ] 任务四：`maxLifetime` vs `wait_timeout` 的坑 + 每实例乘法算连接数 ⭐
- [ ]（进阶）任务五：泄漏检测告警观察
- [ ] 任务六：池大小公式 + 防死锁最小池计算
- [ ] 任务七：连接池打满事故排查（推理链）

> 每个实验都要贴**改了哪个参数 + 请求 + `hikaricp.*` 指标真实数值/日志**，不能只写结论。做完把 `application.yml` 改回起点值（`maximum-pool-size: 2`、泄漏检测关掉），方便下次复用。

---

## 五、交付说明（完成后填写）

```markdown
完成时间：
环境：hikari-pool-lab（8081）连 mysql84 / 库 mall / JDK 21 目标
完成任务：观察 1-3；maxLifetime 分析 4；进阶 5：做 / 未做；分析 6-7

### 观察线（贴 hikaricp.* 数值）
- 基线：connections=2 idle=2 active=0……
- 池耗尽：pool=2 并发4 → active=2 pending=2，req_ 超时 5s HTTP500，timeout 计数 +2……
- 调大池：pool=5 并发4 → 全 200，pending=0；但为什么不能一味调大……
- maxLifetime：wait_timeout=__，max_connections=__，10 实例×20 = __ 对比 max_connections……

### 进阶 / 分析
- 泄漏检测：日志告警……
- 池大小：8核算式=__；防死锁最小池=__
- 事故排查：根因__、排查顺序__、为什么不先调大池__

遇到的问题：
尚未完成 / 需 review 的部分：
```

---

## 六、提交后如何请求 Review

完成后直接说：

> Review 作业 07（M02），只指出错误，不直接给答案。

我会按固定格式检查：结论、错误清单（定位到你读错的指标、算错的池大小、或对"调大池"的误判）、改进建议、架构视角（池是每实例的、maxLifetime 与 DB 空闲超时的配合、慢 SQL/长事务如何吃连接、混合负载拆池）、可选优化、下一步。

> 本章 Review 会特别盯：**"池不是越大越好"想没想通、active/pending/timeout 会不会读、maxLifetime 的坑知不知道**——这三点是"能不能把连接池配对、出问题会排查"的分水岭，也是第 08/10 章连接池在 `product-service` 落地的地基。
