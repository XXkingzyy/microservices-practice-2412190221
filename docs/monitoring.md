# 订餐微服务 · 监控与链路追踪

网关统一处理鉴权。订单服务通过 OpenFeign 查询用户和菜品，订单事务提交后发布 RabbitMQ 事件，用户服务接收并写入通知。三个业务库 userdb、menudb、orderdb 在当前 Compose 中共用一个 MySQL 实例，账号按库隔离。一个 MySQL 实例仍是共同故障点。

~~~mermaid
flowchart LR
  G[Gateway] --> O[order-service]
  G --> M[menu-service × 2]
  G --> U[user-service]
  O -->|Feign| U
  O -->|Feign| M
  O -->|提交后发布| Q[RabbitMQ]
  Q -->|订单通知| U
  O --> OD[(orderdb)]
  M --> MD[(menudb)]
  U --> UD[(userdb)]
~~~

## 本地启动

从仓库根目录运行。已有 .env 时保留原文件，新增随机的 GRAFANA_PASSWORD。新环境先复制 .env.example 为 .env，按 README 填写所有密钥与演示密码，采用不带引号的 KEY=value 形式。独立实验将 FOOD_SPRING_PROFILES 留空，若要启用配置中心，先按 docs/configuration.md 导入配置。不要提交 .env。确保 Docker Desktop 运行，8080、8848、9848、18080、13306、15672、9411、19090、13000 未被其他项目占用。

~~~bash
docker compose -f compose.yaml -f compose.monitoring.yaml up -d nacos
# 首次启动在 http://127.0.0.1:18080 初始化管理员，密码与 NACOS_PASSWORD 一致
docker compose -f compose.yaml -f compose.monitoring.yaml up -d --build --scale menu-service=2
docker compose -f compose.yaml -f compose.monitoring.yaml ps
python3 scripts/monitoring-test.py
~~~

监控为可选覆盖文件。基础 Compose 不启动监控组件。上面给出从源码构建的方式。本机验证使用 JDK 25 和 Maven 分别在 services 下四个工程执行 mvn -B package，随后用下面的预构建方式运行。两个方式任选其一，保持 Compose 项目名称一致。

~~~bash
docker compose -p food13 -f compose.yaml -f compose.prebuilt.yaml -f compose.monitoring.yaml up -d --build --scale menu-service=2
docker compose -p food13 -f compose.yaml -f compose.prebuilt.yaml -f compose.monitoring.yaml stop
~~~

本机已运行时直接访问下表。重启已构建的实例可将最后一行 stop 改为 start。脚本需要 Python 3，每次会创建一组新顾客、菜品和订单，保存一条真实通知，不清库。等待目标就绪和链路入库各最多 120 秒，检查失败返回非零。为复现实验保留 FOOD_TRACE_SAMPLE=1.0，真实部署按流量降低采样率。

|入口|用途|
|---|---|
|[Grafana](http://127.0.0.1:13000/d/food-overview)|账号 admin，首次密码来自 .env 的 GRAFANA_PASSWORD，后续由数据卷保存。看板和数据源随镜像加载。|
|[Prometheus Targets](http://127.0.0.1:19090/targets)|每 10 秒刷新 Docker DNS，每 5 秒采集。双菜单实例时应见 5 个健康目标。|
|[Alerts](http://127.0.0.1:19090/alerts)|目标持续不可用一分钟或最近五分钟出现通知消费失败。仅在本地展示，无外部推送。|
|[Zipkin](http://127.0.0.1:9411/zipkin/)|按脚本打印的 Trace ID 打开链路。未配置持久存储，重启可能丢失。|

Prometheus 保留三天数据。Grafana、Prometheus 和 Zipkin 仅绑定宿主机回环地址。外部网关保留 GET /actuator/health，指标单独使用容器内的 9080。其他三个业务服务沿用容器内部端口且无宿主机映射。Grafana 的八个面板展示健康实例、已提交订单、网关请求速率、服务 P95、网关 5xx 比例、通知处理结果、JVM 堆和数据库连接。无流量时 P95 可能为空，运行脚本并等待两轮抓取后查看。进程计数会随重启归零，不能作为订单台账。

## 网关接口速查

|请求|说明|
|---|---|
|POST /api/auth/login|提交 username 和 password，读取 accessToken。受保护请求携带 Bearer 令牌。|
|POST /api/customers|创建顾客，填写 name、email、phone。|
|GET /api/customers/{id}|查询顾客。|
|POST /api/dishes|管理员创建菜品，填写 name、category、price、available。|
|GET /api/dishes 或 /api/dishes/{id}|公开查询，详情响应头 X-Menu-Instance 可核对实例。|
|POST /api/orders|提交 customerId 与 items 数组，每项含 dishId 和 quantity。金额由服务端计算。|
|GET /api/orders 或 /api/orders/{id}|查询列表或详情。|
|POST /api/orders/{id}/confirm 或 /complete|依次确认和完成订单。|
|DELETE /api/orders/{id}|取消待确认订单。|
|GET /api/customers/{ownerId}/order-notifications/{recordId}|按顾客及订单 ID 核对通知。|

## 实测记录与局限

2026-12-17，网关 2 项、用户 4 项、菜单 2 项、订单 8 项测试通过。GitHub Actions 配置在 .github/workflows/service-tests.yml，本地只验证了 Maven 测试和工作流 YAML 解析。未运行远程 Actions。

最后一次测试的订单为 78227ea6-948d-4d1b-b02c-5f40ebd75213，Trace ID 为 e94c4790d54a45dbaa042bef8bc5fa1a。四个服务的 SERVER 跨度和订单 PRODUCER、用户 CONSUMER 出现在同一条链路中。food_orders_committed_total 和 food_notifications_total{result="success"} 均由 1 增到 2。外部网关健康检查返回 200，未登录访问指标返回 401。两条告警规则加载正常，未注入故障测试触发过程。

订单指标在事务提交后计数。通知区分 success、failure、duplicate 三种低基数标签，不使用订单 ID 作标签。现有发布器仍可能在订单提交后、消息发布前退出，建议下一步引入本地 Outbox、重试和失败积压监控。用户角色校验也应结合资源归属测试，避免普通用户读取他人订单。以上两项未在本轮改变业务行为。

对应课程材料为[第 13 章](https://ms.26459233.xyz/slides/slides/13/index.html)、[实践说明](https://ms.26459233.xyz/slides/slides/13/practice.pdf)、[第 15 章](https://ms.26459233.xyz/slides/slides/15/index.html)及[第 16 章](https://ms.26459233.xyz/slides/slides/16/index.html)。
