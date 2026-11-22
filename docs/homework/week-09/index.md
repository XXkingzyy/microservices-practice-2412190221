# 第 09 周：API 网关与认证授权

## API Gateway

在 `services/gateway-service/` 新建 Spring Cloud Gateway 工程。根目录 Compose 将网关绑定到 `127.0.0.1:8080`；三个订餐业务路由分别指向 `user-service`、`menu-service`、`order-service`，另有三条选课路由。访问 `GET /actuator/health` 返回 200；联调确认菜单、顾客、订单三条路由均返回 200。

```bash
docker compose up -d --build
curl -i http://127.0.0.1:8080/actuator/health
curl -i http://127.0.0.1:8080/api/dishes
```

![Gateway 路由和健康检查](screenshots/01-gateway.png)

## 认证服务

`POST /api/auth/login` 对照用户库 BCrypt 哈希校验密码，通过后返回 15 分钟有效的 JWT。环境变量设置初始密码；库中只有 BCrypt 哈希。测试账号是 `demo-user`（USER）和 `demo-admin`（ADMIN），密码由本地配置提供。两种角色登录均返回 200，错误密码测试返回 401。

```bash
mvn -f services/user-service/pom.xml test
```

![登录和密码哈希](screenshots/02-login.png)

## 网关鉴权

订单、顾客和选课路由需要有效 Token；菜单写请求要求 ADMIN。网关先丢弃客户端传来的身份头，再用验签后的声明重新设置。普通账号伪造管理员身份仍返回 403；无 Token 或无效 Token 调用订单均为 401；管理员请求通过鉴权，到达菜单服务的请求体校验。Compose 不发布下游端口，菜单服务还会检查管理员角色。完整路由和信任边界见[安全设计](../../security.md)。

```bash
mvn -f services/gateway-service/pom.xml test
```

![鉴权策略及 HTTP 响应](screenshots/03-authorization.png)

## 测试脚本

启动前在本地 `.env` 配置 `APP_AUTH_JWT_SECRET`（至少 32 个随机字节的 Base64 字符串）和两个账号密码。配置示例只列变量名。运行测试前，把本地密码配置同步到脚本所在 shell 环境。

```bash
bash scripts/auth-test.sh
docker compose --profile classroom up -d --build
CHECK_CLASSROOM=1 bash scripts/auth-test.sh
```

测试脚本逐项断言 HTTP 状态，任何不符立即退出非零状态；成功输出 `PASS all gateway/auth checks`。本次三项 Maven 模块构建合计 8 个测试通过；以 Java 25 和 H2 启动真实网关及四个后端进行联调，13 项 HTTP 检查通过。下面的结果来自本机进程；Compose 文件用于容器部署。

![真实联调脚本输出](screenshots/04-auth-test.png)

## 课内选课验证

通过网关请求学生接口：未带 JWT 创建学生返回 401；登录后携带有效 JWT 创建返回 201，使用返回的 ID 查询学生返回 200。

![课内选课网关配置](screenshots/classroom-code.png)

![课内选课运行结果](screenshots/classroom-run.png)
