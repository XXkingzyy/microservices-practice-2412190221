# 第 10 周 · 配置管理与部署

## 配置中心

订餐系统的 `user-service`、`menu-service` 和 `order-service` 加入 Nacos Config starter，并通过 `nacos-config` profile 使用 `spring.config.import` 导入 `FOOD_CONFIG/common-mysql.yaml`。三个服务共享 Hikari 池大小，各自使用原有数据库。用户服务再导入 `FOOD_CONFIG/user-service.yaml`，订阅 JWT 有效期。

在仓库根目录按 [README](../../../README.md) 设置自己的 `.env`，然后在 Bash 中执行：

```bash
docker compose -p wk10-jzy up -d nacos mysql
# 首次使用时在 http://localhost:18080/ 初始化本地 Nacos 管理员。
set -a
source ./.env
set +a
bash scripts/config-test.sh seed
docker compose -p wk10-jzy -f compose.yaml -f compose.week10.verify.yaml \
  up -d --build user-service menu-service order-service gateway-service
bash scripts/config-test.sh verify --namespace dev --updated-ttl 600
```

`seed` 会在开发和测试命名空间发布缺失的本地样例。它会保留已存在的配置。验证时检查三个服务的 `hikaricp.connections.max` 和登录响应，有实际差异时以 Nacos 和应用返回为准。验证用端口通过 Compose 叠加文件绑定到本机回环地址。

在实际运行的 Nacos 3.2.4 和 MySQL 容器中，三个服务报告的 Hikari 上限与所选命名空间一致。详见[配置与指标截图](screenshots/01-config-center.png)。

## 多环境配置

`dev` 和 `test` 使用不同命名空间，并复用 Data ID 与 Group 命名。开发环境池上限 8，JWT 默认 750 秒。测试环境池上限 4，JWT 默认 360 秒。生产模板位于 `nacos-config/prod/`，实际使用时先在生产 Nacos 创建独立命名空间并发布经审核的配置。见 [Data ID、Group 和用途](../../configuration.md)。

```bash
export FOOD_CONFIG_NAMESPACE=test
docker compose -p wk10-jzy -f compose.yaml -f compose.week10.verify.yaml \
  up -d user-service menu-service order-service
bash scripts/config-test.sh verify --namespace test --updated-ttl 600
```

本次测试通过验证端口调用用户服务。切换命名空间会重建业务容器，本地网关可能缓存旧容器地址。若继续验证网关链路，可在业务容器就绪后执行 `docker compose -p wk10-jzy restart gateway-service`。

## 动态配置验证

用户服务用 `@RefreshScope` 重读 JWT 有效期。脚本先登录记录 `expiresIn` 与 JWT 中的 `exp - iat`，再向 Nacos 发布临时值并轮询登录结果。前后对照 `process.start.time`，最后恢复原配置并确认登录返回原有效期。脚本输出有效期、池大小和进程启动时间。

开发环境实测 750 → 600 → 750 秒，测试环境实测 360 → 600 → 360 秒。测试期间各环境内的用户 JVM 启动时间保持一致。四个本次修改模块共 16 项 Maven 测试通过。详见[动态刷新截图](screenshots/02-dynamic-refresh.png)。

## 安全配置

真实密码和密钥通过本地 `.env` 注入。`.env.example` 只提供示例字段，Nacos 样例包含连接池参数、JWT 有效期与课堂预警阈值。脚本运行时从环境变量读取凭据，登录产生的 Token 只在内存中用于断言。

```bash
git check-ignore .env
git ls-files .env .env.example
```

第一条应识别 `.env`，第二条只列出 `.env.example`。发布真实环境配置时，分别授权开发、测试和生产命名空间，对密码和签名密钥使用专用管理渠道。

## 课堂实践

课内校园选课单独使用 `public / DEFAULT_GROUP`。运行 `bash scripts/config-test.sh seed-classroom` 后，启用 Compose 的 `classroom` profile，启动学生、课程、选课服务。通过网关创建容量为 10 的课，同一学生第一次选课后退课。将 `enrollment-service-dev.yaml` 的 `coursehub.enrollment.warning-threshold` 从 0.8 改成 0.1 后再次选课。比较 `docker compose logs enrollment-service` 中的同课程日志，并用容器 ID 和 `StartedAt` 检查服务重启情况。

实测两次选课均返回 HTTP 201，人数同为 1/10。阈值从 0.8 降到 0.1 后触发预警，容器 ID 和启动时间一致，结束后退课并恢复阈值。见[代码截图](screenshots/classroom-code.png)和[运行截图](screenshots/classroom-run.png)。

对应课件为[第 10 讲《配置中心与服务部署》](https://ms.26459233.xyz/slides/slides/10/index.html)。接口操作和阈值步骤见[课堂实践说明](https://ms.26459233.xyz/slides/slides/10/practice.pdf)。
