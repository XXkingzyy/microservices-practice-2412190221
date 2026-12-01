# 第 11 周：异步消息

## 设计领域事件

基于课件 Todo 通知的模式，订单创建成功后由 order-service 发布 `order.created.v1`，user-service 消费后写入订餐通知。校园选课练习由 enrollment-service 发布事件，由复用 student-service 工程的独立容器 classroom-notification-service 处理。契约与示例见[消息设计](../../messaging.md)。

## 集成 RabbitMQ

根目录 Compose 使用 `rabbitmq:4.3.6-management`，Broker 数据存入命名卷，管理界面绑定到 `127.0.0.1:15672`。在本地 `.env` 增加 `RABBITMQ_USER`（默认 `course`）和 `RABBITMQ_PASSWORD`，保留上周 Nacos、数据库、JWT 的设置。

首次启动 Nacos 时，先运行 `docker compose up -d nacos`，在本地控制台 `http://127.0.0.1:18080/` 初始化管理员。已按[第 10 周说明](../week-10/index.md)发布配置的环境可继续使用 `nacos-config`。用全新的 Nacos 复现本周消息实验时，可暂时在启动命令前把两个 profile 设为空，使用服务自带的配置：

```bash
FOOD_SPRING_PROFILES= CLASSROOM_SPRING_PROFILES= docker compose --profile classroom up -d --build
docker compose --profile classroom ps
docker compose --profile classroom logs order-service user-service enrollment-service classroom-notification-service
```

生产者记录 `PUBLISHED` 或 `PUBLISH_FAILED`，消费者记录 `CONSUMED`、`DUPLICATE` 或 `CONSUME_FAILED`。处理失败会进入死信队列。

![同一订单事件和选课事件的发送与消费日志](screenshots/01-rabbitmq-delivery.png)

## 可观察证据

同一个事件应能用 `eventId` 在生产、消费日志中关联，并通过网关查询到保存的通知。管理界面可检查 `food.order.notification`、`classroom.enrollment.notification` 和各自的死信队列。没有对应通知的资源返回 404，消费成功后对应资源返回 200。

2026-12-01 使用 Docker Compose、RabbitMQ 4.3.6、真实业务服务和网关验证。订餐通知查询返回 200；正常选课通知返回 200；暂停课堂消费者时创建选课仍返回 201，队列待处理数为 1、消费者数为 0。恢复后同一选课记录的通知返回 200，主队列待处理数回到 0。三次通知各自的生产和消费日志均与 API 返回的事件 ID 一致。

![队列计数和通知 API 结果](screenshots/02-observable.png)

## 测试

从仓库根目录执行。脚本需要 Bash、curl 和 Python 3；在当前 shell 中设置与部署一致的 `AUTH_ADMIN_PASSWORD`，使用非默认 Compose 项目名时也要设置 `COMPOSE_PROJECT_NAME`。等网关及业务服务启动完成，再运行以下命令：

```bash
bash scripts/message-test.sh
bash scripts/message-test.sh --classroom
bash scripts/message-test.sh --pause-classroom
mvn -f classroom/student-service/pom.xml -Dtest=NotificationListenerTest test
```

脚本会建立独立测试数据、创建订单（可选创建选课记录）并轮询通知 API；它核对事件类型与订单或选课记录 ID，超时或 HTTP 状态异常时以非零状态退出。

`--pause-classroom` 对应课件的暂停与恢复实践：先验证正常选课通知并退课，再停止课堂通知消费者，保持学生和课程服务在线。选课返回 201 后记录等待的消息数，恢复消费者，查到对应通知后退课。课堂通知进程沿用 student-service 工程，但使用自己的容器和数据库，暂停时不影响学生校验。

订单、用户、选课、网关和课堂去重测试共 17 项通过。去重测试向监听器两次投递同一个事件，独立 H2 数据库里只保留一条通知。

![端到端脚本结果](screenshots/03-message-test.png)

![课堂选课事件、发布者与消费者](screenshots/classroom-code.png)

![课堂正常链路、消费者暂停与恢复](screenshots/classroom-run.png)
