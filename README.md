# 小满食堂：四服务、四独立 MySQL

顾客与登录、菜单、订单、订单通知是四个业务服务。订单服务向 RabbitMQ 发布事件；通知服务异步消费，写入自己的 `notificationdb`，并按事件和订单去重。历史查询路径保持不变：`GET /api/customers/{customerId}/order-notifications/{orderId}`，仍需登录。

| 业务 | 独立数据库容器 | 数据库 |
| --- | --- | --- |
| 顾客 | mysql-user | userdb |
| 菜单 | mysql-menu | menudb |
| 订单 | mysql-order | orderdb |
| 通知 | mysql-notification | notificationdb |

四台 MySQL 各有独立容器、业务账号和数据卷。通知服务生产运行使用 MySQL，H2 仅用于单元测试。网关统一入口，菜单部署两个实例并经 Nacos 发现。

## 从干净目录运行（Linux / WSL）
需要 Docker Compose v2、Python 3。本启动方式从源码构建；若自己用 JDK 25 / Maven 先构建各模块 JAR，也可加上 `compose.prebuilt.yaml` 使用预构建模式。

```bash
python3 scripts/prepare-four-service-env.py # 仅首次，无 .env 时生成随机密码
bash scripts/start-wsl.sh
```

网关默认为 http://127.0.0.1:38081；Nacos 38848、Prometheus 39091、Grafana 33001、Zipkin 39411。现有卷必须使用其原凭据，不要重新生成 .env。不要提交该文件。

```bash
export COMPOSE_PROJECT_NAME=foodfourlab COMPOSE_FILE=compose.yaml:compose.monitoring.yaml
bash scripts/db-instance-test.sh
# 以下会创建测试记录，仅在隔离验收环境执行
python3 scripts/monitoring-test.py
# 停止本项目但保留数据卷
docker compose stop
```

完整验收包括：四库身份及独立卷、网关登录及权限、下单到通知、管理员确认和完成、六个 Prometheus 抓取目标（含两个菜单实例）、Grafana 和 Zipkin 消息链路。不要把启动新项目当作数据迁移：已有三服务运行环境若要切换，应先停止写入并备份，再将旧用户库通知表导入新通知库，迁移前后核对完整数据及独立库身份，旧卷留作恢复。此公开仓库不含运行数据。

---

下面是历次课程作业记录；旧周次端口、三库架构及命令只适用于对应版本。

> **当前验收版为三个独立 MySQL 实例。** 从 D:\Xiaoman\启动三实例.cmd 打开，网关 http://127.0.0.1:18081/。见 [三实例验收说明](docs/三实例验收说明.md)。以下涉及旧架构或 8080 的历史命令不作为当前入口。

**本次验收请先看[运行说明与依赖版本](docs/验收运行说明.md)和[现场原始命令](docs/现场原始命令.txt)。下方各周记录保留历史部署方式。**

# 小满食堂 · 订餐微服务

[打开本机点餐页面](http://127.0.0.1:8080/) · [三分钟演示与答辩说明](docs/demo.md)


从[当前架构、网关 API 和监控启动指南](docs/monitoring.md)开始。另见[第 12 周扩容验证](docs/homework/week-12/index.md)。下方单体工程的 /api/food 路径只适用于历史实验。
> 第 11 周新增 RabbitMQ 异步通知：[实施与验证](docs/homework/week-11/index.md) · [事件契约](docs/messaging.md)。启动 Compose 前，在本地 `.env` 设置 `RABBITMQ_PASSWORD`。
>
> Nacos Config 部署与验证见[作业 10](docs/homework/week-10/index.md)和[配置清单](docs/configuration.md)。第 09 周网关和历史作业的命令保留在下方。

## 第 10 周本地环境变量

在仓库根目录复制 `.env.example` 为 `.env`。设置自己的 MySQL root 密码、Nacos 管理员密码、Nacos 服务端身份键和值，以及两个不同的登录演示密码。JWT 签名密钥与 Nacos Token 分别使用至少 32 个随机字节并做 Base64 编码，例如各执行一次 `openssl rand -base64 32`。Compose 从本地 `.env` 读取这些值，Git 会忽略该文件。单独启动 Java 进程时，在所属 shell 中设置对应环境变量。

`FOOD_SPRING_PROFILES=nacos-config` 启用订餐配置导入，`FOOD_CONFIG_NAMESPACE=dev` 选择开发环境，切换到测试环境时改成 `test` 后重新创建业务服务。先启动 Nacos 并初始化管理员，再上传配置样例和启动应用。课堂练习使用独立的 `CLASSROOM_SPRING_PROFILES` 和 `CLASSROOM_CONFIG_NAMESPACE`。

## 第 07 周启动与测试

1. `cp .env.example .env`，填写本地随机 Token、identity 与管理员密码，勿提交 `.env`。
2. `docker compose up -d nacos mysql`，访问 http://localhost:18080/ 完成管理员密码初始化。
3. `docker compose up -d --build user-service menu-service order-service`。
4. 在 public / PERSONAL_GROUP 查看 user-service、menu-service、order-service 三个实例。8848 是服务端口，9848 是 SDK gRPC 端口，18080 是控制台。
5. `bash scripts/smoke-test.sh`，再执行 `python scripts/verify-business.py --outage`。后者会临时停止并恢复 menu-service。

各服务测试分别运行：

```bash
cd services/user-service && mvn test
cd services/menu-service && mvn test
cd services/order-service && mvn test
```

上述命令分别从仓库根目录选一行执行。测试不连接真实 MySQL 或 Nacos，使用 H2 与 Mockito/MockRestServiceServer。要求 Java 25、Maven 3.9+；Windows 也可在服务目录使用原单体 Maven Wrapper 的绝对路径运行。

课内选课三个服务位于 `classroom/`，使用同一根 Compose 的 `classroom` profile，端口 8091–8093，分组 COURSE_GROUP，独立 H2 文件库：

```bash
docker compose --profile classroom up -d --build student-service course-service enrollment-service
```

持久数据保存在命名卷，`docker compose down` 保留数据；不要用 `down -v` 清除已有作业数据。每次创建业务操作前重新查询 DiscoveryClient，不将 Compose DNS 固定地址冒充 Nacos 发现。

版本依据：[Alibaba 官方兼容说明](https://sca.aliyun.com/docs/2025.x/overview/version-explain/)，Nacos 部署参考 [3.2 Docker 快速开始](https://nacos-group.github.io/en/docs/v3.2/quickstart/quick-start-docker/)。

---

# microservices-practice-2412190221

《微服务开发与实践》课程个人练习仓库。**项目主题：订餐系统** —— 以"用户-菜单-订单"的点餐核心链路为载体，按课程进度完成需求分析、单体实现、微服务拆分、测试与部署。

## 课程信息

- **课程名称**：微服务开发与实践
- **姓名**：金正宇
- **学号**：2412190221

## 项目简介

一个简单的订餐系统，核心只有三个业务模块：**用户、餐厅菜单、订单**。从单体应用起步，后续按业务边界拆分为三个独立服务，作为课程实践作业的载体。

## 技术栈

| 类别 | 选型 |
|------|------|
| 语言 | Java 25（OpenJDK 25 LTS） |
| 框架 | Spring Boot 4.0.x（Spring MVC + Spring Boot Actuator） |
| 构建 | Maven 3.9（项目内置 Maven Wrapper，`./mvnw`） |
| 配置 | `application.yml`（统一配置入口） |
| 测试 | JUnit 5 + Spring Boot Test（MockMvc） |
| 包名 | `com.zjgsu.jzy`（Group / Package name 按课程要求设置） |

## 运行环境要求

| 工具 | 要求 |
|------|------|
| Java | OpenJDK 25（LTS） |
| Maven | 3.9 及以上（也可直接使用项目内置 `./mvnw`） |

## 快速开始（在 monolith/ 目录内执行）

```bash
cd monolith

# 1. 编译并运行全部测试
./mvnw test

# 2. 启动应用（开发模式，监听 8080）
./mvnw spring-boot:run

# 3. 或先打包再运行
./mvnw package
java -jar target/food-ordering-0.0.1-SNAPSHOT.jar
```

> Windows 下将 `./mvnw` 替换为 `.\mvnw.cmd`。应用默认端口 **8080**（见 `monolith/src/main/resources/application.yml`）。

## 历史单体接口

### 基础接口

| 接口 | 地址 | 说明 |
|------|------|------|
| 问候接口 | `GET http://localhost:8080/hello` | 返回欢迎问候语，验证服务可访问 |
| 健康检查 | `GET http://localhost:8080/actuator/health` | 返回 `{"status":"UP"}`，验证应用运行状态 |

### 订餐业务接口（第 04 周大作业）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/food/dishes` | 创建菜品 |
| GET | `/api/food/dishes` | 查询所有菜品 |
| GET | `/api/food/dishes/{id}` | 按 ID 查询菜品 |
| POST | `/api/food/orders` | 下单（总价由后端累加） |
| GET | `/api/food/orders` | 查询所有订单 |
| GET | `/api/food/orders/{id}` | 按 ID 查询订单 |
| POST | `/api/food/orders/{id}/confirm` | 确认订单（仅 PENDING） |
| POST | `/api/food/orders/{id}/complete` | 完成订单（仅 CONFIRMED） |
| DELETE | `/api/food/orders/{id}` | 取消订单（仅 PENDING） |

### 选课接口（第 04 周课内实践）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/courses` | 创建课程 |
| GET | `/api/courses` | 查询所有课程 |
| POST | `/api/students` | 创建学生 |
| POST | `/api/enrollments` | 选课 |
| GET | `/api/enrollments/student/{studentId}` | 查询学生选课记录 |
| DELETE | `/api/enrollments/{id}` | 退课 |

## 第 04 周：单体应用与数据库持久化

订餐系统的业务建模见 [docs/project-proposal.md](docs/project-proposal.md)，数据库设计见 [docs/database.md](docs/database.md)，本周记录见 [docs/homework/week-04/](docs/homework/week-04/)。

### 启动命令

```bash
cd monolith
./mvnw spring-boot:run        # 启动应用，监听 8080
```

### 可直接运行的 curl 示例

```bash
# 1. 创建菜品 → 201
curl -i -X POST http://localhost:8080/api/food/dishes \
  -H "Content-Type: application/json" \
  -d '{"name":"宫保鸡丁","category":"川菜","price":28.00,"available":true}'

# 2. 下单（2 份麻婆豆腐，总价 44.00 由后端计算）→ 201
curl -i -X POST http://localhost:8080/api/food/orders \
  -H "Content-Type: application/json" \
  -d '{"customerName":"张三","items":[{"dishId":"<菜品ID>","quantity":2}]}'

# 3. 查询菜品列表 → 200
curl http://localhost:8080/api/food/dishes

# 4. 取消订单 → 204
curl -i -X DELETE http://localhost:8080/api/food/orders/<订单ID>
```

> `<菜品ID>` / `<订单ID>` 为创建接口返回的 id（UUID）。

### 本地 MySQL 安装与连接配置

1. 安装 MySQL 8（Windows 可下载 MySQL Installer 或使用 `docker run -d -p 3306:3306 -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=course mysql:8.0`）。
2. 建库与用户（或直接使用 root）：

   ```bash
   mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS course;
   CREATE USER IF NOT EXISTS 'course'@'localhost' IDENTIFIED BY '';
   GRANT ALL PRIVILEGES ON course.* TO 'course'@'localhost';
   FLUSH PRIVILEGES;"
   ```

3. 应用默认连接 `jdbc:mysql://localhost:3306/course`（用户名 `course`，密码为空，见 `monolith/src/main/resources/application.yml`）。如需自定义，用环境变量覆盖：

   ```bash
   set DB_URL=jdbc:mysql://localhost:3306/course
   set DB_USER=course
   set DB_PASSWORD=
   ```

4. 表由 JPA 自动创建（`ddl-auto: update`），启动时 `data.sql` 幂等导入示例菜品（`INSERT IGNORE`，可重复运行）。

### 测试

```bash
cd monolith
./mvnw test
```

测试使用 H2 内存库（`create-drop`），自动准备数据并重复通过。结果：`Tests run: 27, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS`。

## 第 05 周：Docker 容器化

将订餐单体应用与 MySQL 容器化（多阶段构建 + Compose 一键编排），本周记录见 [docs/homework/week-05/](docs/homework/week-05/)。

### 配置模板复制

```bash
cp .env.example .env     # Windows: copy .env.example .env
# .env 已加入 .gitignore，不会提交真实密码
```

### 构建镜像（仓库根目录）

```bash
docker build -t food-ordering:week05 ./monolith
docker images | grep food-ordering
```

### 启动与查看状态

```bash
docker compose up -d --build   # 一键构建并后台启动 app + mysql
docker compose ps              # 查看两个服务状态（均应为 running）
docker compose logs app        # 查看应用日志
```

### 停止

```bash
docker compose down            # 停止并移除容器（保留数据卷，数据不丢）
docker compose down -v         # ⚠️ 慎用：删除数据卷，会清空所有数据
```

### 健康接口与业务 API 请求示例

```bash
# 健康检查
curl -i http://localhost:8080/actuator/health

# 创建菜品（创建业务数据）→ 201
curl -i -X POST http://localhost:8080/api/food/dishes \
  -H "Content-Type: application/json" \
  -d '{"name":"宫保鸡丁","category":"川菜","price":28.00,"available":true}'

# 查询菜品列表 → 200
curl http://localhost:8080/api/food/dishes

# 下单（总价由后端累加）→ 201
curl -i -X POST http://localhost:8080/api/food/orders \
  -H "Content-Type: application/json" \
  -d '{"customerName":"张三","items":[{"dishId":"<菜品ID>","quantity":2}]}'

# 查询订单 → 200
curl http://localhost:8080/api/food/orders
```

> 数据持久化验证：创建数据后执行 `docker compose down`（不带 `-v`）再 `docker compose up -d`，重新查询同一条记录，确认 id 与关键字段不变。

## 第 06 周：微服务拆分

在保留 `monolith/` 单体版本的基础上，将订餐系统按业务边界拆分为三个微服务，设计文档见 [docs/microservices-design.md](docs/microservices-design.md)，本周记录见 [docs/homework/week-06/](docs/homework/week-06/)。

### 三个微服务

| 服务 | 端口 | 职责 | 独立数据库/账号 | 数据表 |
|---|---|---|---|---|
| `services/user-service` | 8081 | 顾客注册、查询；为下单提供顾客校验 | `userdb` / `user` | `customers` |
| `services/menu-service` | 8082 | 菜品新增、查询；为下单提供菜品校验 | `menudb` / `menu` | `dishes` |
| `services/order-service` | 8083 | 订单创建与状态流转；下单前跨服务校验顾客+菜品 | `orderdb` / `order_user` | `food_orders`、`food_order_items` |

- 跨服务调用：`order-service` 通过 RestTemplate 下单前调用 `GET /api/customers/{id}`（user-service）、`GET /api/dishes/{id}`（menu-service），校验失败返回 404/409/503 且不写入本地数据；RestTemplate 配置连接超时 2s、读取超时 3s。
- 服务地址可被环境变量覆盖（`USER_SERVICE_URL` / `MENU_SERVICE_URL`），Compose 内以服务名互联。
- 数据边界：订单只保存 `customerId` + 姓名快照、`dishId` + 名称/单价快照，不建跨库外键。

### 启动与验证（仓库根目录）

```bash
docker compose up -d            # 一键启动 mysql + 三个微服务
docker compose ps               # 全部 running
bash scripts/smoke-test.sh      # 健康检查 + 跨服务下单成功 + 404/409/503 失败场景
```

## 已实现的业务能力

- ✅ 订餐（单体 + 微服务）：菜品创建与查询、下单（含菜品存在/可售校验、总价后端累加）、订单状态流转（确认/完成/取消）
- ✅ 微服务拆分（第 06 周大作业）：user-service / menu-service / order-service，跨服务校验 + 独立数据库
- ✅ 选课（第 04 周课内实践）：课程/学生/选课记录管理，含重复选课、满员等业务规则
- ✅ 用户（顾客）注册与查询（第 06 周，user-service）
- ⏳ 登录鉴权（后续周次实现）

## 用户角色

| 角色 | 说明 |
|------|------|
| 顾客 | 注册登录、浏览菜单、下单、查看自己的订单 |
| 商家 | 维护菜单菜品、查看订单、接单/完成订单 |

## 功能模块

| 模块 | 职责 |
|------|------|
| 用户模块 | 注册、登录、用户信息管理 |
| 菜单模块 | 菜品列表、菜品详情、商家维护菜品 |
| 订单模块 | 创建订单、订单列表、订单状态更新（接单/完成） |

## 核心业务流程

```mermaid
flowchart LR
    A[顾客注册/登录] --> B[浏览菜单]
    B --> C[下单]
    C --> D[商家接单]
    D --> E[商家完成订单]
    E --> F[顾客查看订单]
```

## 功能结构

```mermaid
flowchart TD
    P[订餐系统] --> G[网关 Gateway]
    G --> U[用户服务]
    G --> M[菜单服务]
    G --> O[订单服务]
    U --> DB1[(用户库)]
    M --> DB2[(菜单库)]
    O --> DB3[(订单库)]
```

## 演进方向

| 阶段 | 目标 |
|------|------|
| 阶段一 | 单体应用，先跑通用户-菜单-订单闭环 |
| 阶段二 | 拆分为用户服务、菜单服务、订单服务三个微服务 |
| 阶段三 | Docker 容器化部署 |
| 阶段四 | 微服务编排与跨服务治理（当前） |

> 先做单体降低复杂度，跑通业务后再按业务边界拆分，风险可控。

## 项目范围

**当前范围**：实现顾客注册登录、菜单浏览与维护、下单与订单状态流转（接单/完成）三个核心模块的单体版本。

**暂不实现**：支付对接、配送跟踪、优惠活动、评价体系、多门店管理。

## 后续可扩展方向

| 方向 | 说明 |
|------|------|
| 认证 | 引入 JWT/OAuth2 统一鉴权 |
| 服务拆分 | 按用户/菜单/订单边界拆分为独立微服务 |
| 消息 | 引入消息队列处理下单通知、订单状态事件 |
| 事务 | 分布式事务（订单与库存一致性） |
| 监控 | 链路追踪、日志聚合、指标监控 |
| 部署 | Docker 容器化 + Compose 编排 + CI/CD |

## 目录结构

```
.
├── README.md
├── compose.yaml                 # Docker Compose 编排（mysql + 三个微服务，第 06 周）
├── .env.example                 # 环境变量模板（复制为 .env，勿提交真实密码）
├── db/
│   └── init.sql                 # 首次启动创建三个独立数据库与账号（第 06 周）
├── scripts/
│   └── smoke-test.sh            # 健康检查 + 跨服务下单 + 失败场景验证（第 06 周）
├── docs/
│   ├── database.md                # 数据库设计文档（订餐系统）
│   ├── project-proposal.md        # 课程项目选题（订餐系统）
│   ├── microservices-design.md    # 微服务拆分设计（第 06 周）
│   └── homework/
│       ├── week-01/              # 开发环境与个人仓库
│       ├── week-02/              # Java 基础与项目规划
│       ├── week-03/              # Spring Boot 基础
│       ├── week-04/              # 单体应用与数据库持久化（大作业）
│       ├── week-05/              # Docker 容器化（大作业）
│       └── week-06/              # 微服务拆分（大作业）
│           ├── index.md
│           └── screenshots/
├── src/                          # 根目录占位（项目代码位于 monolith/ 与 services/）
│   └── .gitkeep
├── services/                     # 微服务（第 06 周）
│   ├── user-service/             # 8081 顾客（customers，userdb）
│   ├── menu-service/             # 8082 菜品（dishes，menudb）
│   └── order-service/            # 8083 订单 + 跨服务校验（orderdb）
└── monolith/                     # Spring Boot 单体应用（第 04~05 周，拆分起点）
    ├── pom.xml                   # Maven 项目配置
    ├── Dockerfile                # 多阶段构建（第 05 周）
    ├── .dockerignore             # 构建上下文忽略规则（第 05 周）
    ├── mvnw / mvnw.cmd / .mvn/   # Maven Wrapper
    └── src/
        ├── main/
        │   ├── java/com/zjgsu/jzy/
        │   │   ├── FoodOrderingApplication       # 应用主类
        │   │   ├── controller/                   # 选课课内实践接口
        │   │   ├── service/ repository/ model/ dto/ exception/
        │   │   └── food/                         # 订餐系统（第 04 周大作业）
        │   │       ├── model/                    # Dish / Order / OrderItem / OrderStatus
        │   │       ├── repository/               # DishRepository / OrderRepository
        │   │       ├── service/                  # DishService / OrderService（业务规则）
        │   │       ├── controller/               # DishController / OrderController
        │   │       └── dto/                      # DishRequest / OrderRequest
        │   └── resources/
        │       ├── application.yml               # 统一配置
        │       └── data.sql                      # 种子数据（INSERT IGNORE 幂等）
        └── test/java/com/zjgsu/jzy/               # 测试代码（含 food/ 下的订餐测试）
```

## 环境信息

| 工具 | 版本 |
|------|------|
| Java | OpenJDK 25 LTS |
| Maven | 3.9（Maven Wrapper） |
| Git | 2.52.0.windows.1 |
| Docker | 29.8.0（Docker Desktop） |
| Docker Compose | v5.5.1 |

> 每周作业详情见 [docs/homework/](docs/homework/) 对应目录。
## 第 09 周：API 网关与 JWT

项目统一入口为 `http://127.0.0.1:8080`，健康检查为 `GET /actuator/health`。在本地 `.env` 中补齐 `.env.example` 的三个新变量后启动 `docker compose up -d --build`；选课服务用 `docker compose --profile classroom up -d --build`。

| 测试账号 | 角色 | 密码来源 |
| --- | --- | --- |
| `demo-user` | USER，普通接口 | 本地 `AUTH_USER_PASSWORD` |
| `demo-admin` | ADMIN，可新增菜品 | 本地 `AUTH_ADMIN_PASSWORD` |

登录端点为 `POST /api/auth/login`。将两项密码设为脚本环境变量后执行 `bash scripts/auth-test.sh`。详见[第 09 周实验记录](docs/homework/week-09/index.md)和[安全设计](docs/security.md)。
