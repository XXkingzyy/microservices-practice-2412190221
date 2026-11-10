# 第八周：服务通信与负载均衡

## 选择一个跨服务业务流程

订餐系统使用 `POST /api/orders` 作为入口。订单服务先同步查询用户服务的 `GET /api/customers/{id}`，再查询菜单服务的 `GET /api/dishes/{id}`。仅当顾客和全部菜品校验通过时，才在订单库保存订单和明细。调用链路和数据边界见[服务通信设计](../../service-communication.md)。

在仓库根目录配置上一周的 Nacos 和 MySQL 环境变量。使用源码构建启动服务。

```bash
docker compose --profile week08 --profile classroom up -d --build
bash scripts/e2e-test.sh --classroom
```

本次使用 JDK 25 和 Maven 分别对 `services/{user-service,menu-service,order-service}` 及 `classroom/{student-service,course-service,enrollment-service}` 的 `pom.xml` 执行 `mvn clean package`，再用预构建 JAR 的 Compose 配置运行。

```bash
docker compose -f compose.yaml -f compose.prebuilt.yaml --profile week08 --profile classroom up -d --build
bash scripts/e2e-test.sh --classroom
```

脚本默认使用 Python 3。可以通过 `PYTHON` 指定解释器，通过 `COMPOSE_PROJECT_NAME` 和 `COMPOSE_ENV_FILES` 指定现有项目与本地环境文件。脚本会创建独立测试数据，临时停止菜单或课程服务，并在检查结束时恢复。

## 使用 OpenFeign

`CustomerFeign` 和 `MenuFeign` 以 Nacos 服务名调用，不配置目标 IP。由 Spring Cloud LoadBalancer 轮询实例，Feign 客户端设置 2 秒连接和 3 秒读取超时，关闭负载均衡重试。依赖 404 保留资源不存在语义，无实例、网络错误及下游故障映射为 503。业务接口仍返回可检查的 JSON。

本次端到端执行实际下单返回 201，两份单价 28 的菜品合计 56。缺少菜品时返回 404。菜单全部下线时返回带依赖说明的 503。

![PowerShell 中查看的 Feign 客户端源码](screenshots/01-feign.png)

## 负载均衡验证

`week08` profile 增加第二个菜单容器，发布端口分别为 8082、8182，两个容器均以 `menu-service` 注册到 `PERSONAL_GROUP`。订单服务的 Feign 客户端读取真实 HTTP 响应的 `X-Menu-Instance`。脚本按当次新建菜品 ID 匹配订单服务日志。

最终复测四次下单的调用顺序为 `menu-a → menu-b → menu-a → menu-b`。四次均返回 201，验证的是调用方实际收到的响应。

![调用方日志与双实例分发](screenshots/02-load-balancing.png)

## 测试

订单模块 8 个测试通过，覆盖正常响应、依赖失败、空响应、资源缺失和失败不写库。菜单、用户、选课模块各 2 个测试通过。六个模块均打包成功。

端到端脚本验证四笔订单落库、缺失菜品 404、菜单下线 503 且订单数仍为 4，以及恢复后新订单 201。选课流程验证 201 和已占用 1 席，课程下线时退课返回 503 并保留选课记录，恢复后退课返回 204、已占用回到 0。

选课名额写入发生读取超时时，远端结果可能未知。远端可能已执行，不能把超时当作成功，也不能在核对结果前直接重放请求。当前实现不提供分布式事务或幂等令牌。

![测试与端到端失败验证](screenshots/03-tests.png)

## 课内实践

选课服务保留占用和释放名额流程，使用 `CourseFeign` 与 `StudentFeign` 在 `COURSE_GROUP` 内同步调用。运行 `bash scripts/e2e-test.sh --classroom-only` 可独立验证。

![课内 Feign 客户端](screenshots/04-classroom-code.png)

![选课、下线和退课运行结果](screenshots/05-classroom-run.png)
