# Nacos 配置中心

订餐系统把配置中心和服务发现分开设置。三个业务服务继续在注册分组 `PERSONAL_GROUP` 中互相发现，从 `FOOD_CONFIG` 读取配置。通过 `FOOD_CONFIG_NAMESPACE` 选择配置命名空间，`NACOS_NAMESPACE` 仍负责服务发现。

| Namespace ID | Group | Data ID | 读取方及用途 |
| --- | --- | --- | --- |
| `dev` | `FOOD_CONFIG` | `common-mysql.yaml` | 三个订餐服务启动时读取 Hikari 最大连接数 8、最小空闲数 2 |
| `dev` | `FOOD_CONFIG` | `user-service.yaml` | 用户服务签发新 JWT 的有效期 750 秒 |
| `test` | `FOOD_CONFIG` | `common-mysql.yaml` | 三个订餐服务启动时读取最大连接数 4、最小空闲数 1 |
| `test` | `FOOD_CONFIG` | `user-service.yaml` | 用户服务签发新 JWT 的有效期 360 秒 |
| `prod` | `FOOD_CONFIG` | `common-mysql.yaml` | 生产配置示例。最大连接数 12、最小空闲数 3 |
| `prod` | `FOOD_CONFIG` | `user-service.yaml` | 生产配置示例。有效期 900 秒 |
| `public` | `DEFAULT_GROUP` | `common-mysql.yaml` | 课堂选课服务的 Hikari 最大连接数 6、最小空闲数 1 |
| `public` | `DEFAULT_GROUP` | `enrollment-service-dev.yaml` | 课堂选课服务容量预警阈值 0.8 |

示例按环境存放在 [nacos-config/](../nacos-config/)。开发和测试命名空间使用相同的 Data ID，配置值各自保存。生产模板由有发布权限的运维人员发布到独立的 `prod` 命名空间。课堂实验沿用课件的 `public / DEFAULT_GROUP`。

启用 Spring 的 `nacos-config` profile 后，应用使用 `spring.config.import` 导入配置。用户服务按共享配置、服务专属配置的顺序导入。同一次导入中后加载的文件可以覆盖前面的同名键。更高优先级的 Spring 环境变量也可覆盖远程配置。连接池属于启动参数，预警阈值与新签发 JWT 的有效期允许在线刷新。已签发 JWT 的到期时间由该令牌的 `exp` 决定。

数据库密码、Nacos 管理员密码和 JWT 签名密钥由运行环境提供。三个订餐数据库各有独立的连接账号。本地 MySQL 镜像中的演示账号适用于课程实验数据。真实环境使用独立数据库密码、专用 Nacos 应用账号和密钥管理，并按命名空间限制配置发布权限。

实现与复现步骤见 [作业 10](homework/week-10/index.md)。
