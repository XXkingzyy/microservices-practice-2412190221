# 第 12 周 · 菜单服务扩容与数据一致性

## 扩容方案

menu-service 负责菜品创建和查询。实验只改变应用数量，所有请求从 http://127.0.0.1:8080 进入。管理员登录后用 POST /api/dishes 写入，GET /api/dishes/{id} 读取。网关从 Nacos 的 PERSONAL_GROUP 中选择健康实例，每个实例都读写 mysql:3306/menudb。

|阶段|可用实例|核对内容|
|---|---:|---|
|基线|1|创建并读回 A|
|扩容|2|两个不同响应头对应同一条 A|
|停原容器|1|新实例读 A、创建并读回 B|
|恢复后缩容|2 → 1|原实例读回 A 和 B|

若每个实例使用独立本地数据，下一次查询可能找不到上次创建的菜品。共享库让所有副本看到已提交的数据。假设每个连接池上限为 P，两个菜单实例最多可能占用 2P 个连接，还要为其他服务和管理操作留余量。

## 多实例配置

- compose.yaml 中 menu-service 仅暴露内部 8082，不指定 container_name，不映射固定宿主机端口。删除固定 MENU_INSTANCE_ID 后，DishController 已有的 X-Menu-Instance 回退到容器 HOSTNAME。保留旧的 week08 配置但本次不启用。
- services/gateway-service/pom.xml 加入 Nacos Discovery 和 Spring Cloud LoadBalancer。网关的 src/main/resources/application.yml 与 Compose 均使用 lb://menu-service，并关闭负载均衡器的额外缓存。网关和菜单服务使用相同的注册中心、命名空间和组。网关单元测试使用本地模拟后端，测试时关闭 Nacos 发现，两项测试通过。
- services/menu-service/src/main/resources/application.yml 从环境变量读取注册参数和 DB_URL。实际注册地址与容器 IP 逐一匹配，两个实例均健康。

![配置节选、Compose 状态和 Nacos 健康实例](screenshots/12-config.png)

## 扩容验证

在仓库根目录配置本地 .env，按 README 初始化 Nacos 管理员。独立实验可将 FOOD_SPRING_PROFILES 留空，使用默认命名空间和 PERSONAL_GROUP。需要 Docker Compose、Bash 和 Python 3，Windows Git Bash 可通过 PYTHON 指定解释器。请在独立实验项目中执行，脚本会实际停止、启动并缩减菜单容器，保留数据库和本次新建记录。

~~~bash
docker compose up -d nacos
# 首次运行时在 18080 初始化管理员，使其与 .env 一致
docker compose up -d --build --scale menu-service=1
bash scripts/scaling-test.sh
~~~

本次使用 wk12jzy 独立 Compose 项目，沿用第 11 周未改动的 user、menu、order 本地镜像。网关用 JDK 25、Maven 打包后通过 compose.prebuilt.yaml 构建。本机覆盖文件仅选择已有业务镜像。上述命令可直接从源码构建。脚本执行的主要操作如下。

~~~bash
docker compose up -d --no-deps --scale menu-service=2 menu-service
docker compose ps menu-service
docker stop 826e99922245
docker start 826e99922245
docker compose up -d --no-deps --scale menu-service=1 menu-service
~~~

脚本每次生成新的批次名，从 Compose 动态获取原容器 ID。每轮等待上限为 150 秒，每隔 2 秒重试，单个 HTTP 请求另有超时。写入只发一次，避免超时重发造成重复。脚本逐项校验 ID、名称、价格、分类和可售状态，失败时非零退出。

|菜品|记录 ID|单价|分类|可售|
|---|---|---:|---|---|
|W12-92243ced-A|756e37ef-b768-4067-825e-ad6184d68d98|12.50|lab|true|
|W12-92243ced-B|35aeb948-e733-4f2c-a9a6-48045e4ae670|12.50|lab|true|

1. 原容器 826e99922245 创建 A。扩容后第 6 次检查确认两个健康实例，耗时 10.1 秒。两次 GET 的 X-Menu-Instance 分别为 826e99922245 和 565829f857a6，对应 172.21.0.5 和 172.21.0.9。
2. 停掉 826e99922245 后只剩 565829f857a6。它返回 A，经网关创建 B 后又由它读回 B。
3. 恢复原容器后第 8 次检查确认双实例健康，耗时 14.2 秒。缩容后仅保留 826e99922245，A 和 B 均通过核对。

![脚本实测输出，省略容器启动进度](screenshots/12-run.png)

## 复盘说明

新实例返回了扩容前 A 的 ID 和业务字段，且响应头匹配新增容器。反过来，缩容后的原实例也能读到自己停机时创建的 B。这两次交叉读取验证了共享持久化。

容器显示 running 时应用可能还没完成注册。本次扩容等待了 10.1 秒，因此脚本先匹配 Nacos 健康地址，再通过真实 GET 检查网关是否已刷新。停机后仍能服务，依赖剩余实例就绪、网关路由正常、数据库可达和连接池有余量。实验没有测量吞吐量，也不能证明切换期间零失败。若单库饱和，新连接可能增加排队压力。若该库不可用，两台应用都无法完成依赖数据库的读写。
