
# API 网关与认证授权

客户端向 `POST /api/auth/login` 发送用户名和密码。网关将请求转发给 user-service，后者用 BCrypt 校验数据库中的密码哈希，查出账号角色，签发 15 分钟有效的 HS256 JWT。网关验证签名、签发者、受众、到期时间、主体和角色。调用受保护接口时传入 `Authorization: Bearer <TOKEN>`。

| 网关路径 | Compose 服务 | 权限 |
| --- | --- | --- |
| GET /actuator/health | gateway-service | 公开 |
| POST /api/auth/login | user-service:8081 | 公开，校验登录凭据 |
| /api/customers, /api/customers/** | user-service:8081 | USER 或 ADMIN |
| GET /api/dishes, /api/dishes/** | menu-service:8082 | 公开 |
| POST /api/dishes | menu-service:8082 | ADMIN |
| /api/orders, /api/orders/** | order-service:8083 | USER 或 ADMIN |
| /api/students, /api/students/** | student-service:8091 | USER 或 ADMIN；classroom profile |
| /api/courses, /api/courses/{id} | course-service:8092 | USER 或 ADMIN；classroom profile |
| /api/enrollments, /api/enrollments/** | enrollment-service:8093 | USER 或 ADMIN；classroom profile |

未提供有效 Token 返回 401；身份有效但角色不符返回 403。网关删除来路的 `X-User-Id`、`X-User-Role` 和 Authorization，请求经认证后再从已验签的主体和角色设置身份头。菜单服务在 Compose 环境还会再次判断管理接口的角色。业务服务不发布宿主机端口；容器网络是这一教学部署的信任边界，只有可信服务应加入。若未来部署包含不受信的内部调用方，需要在下游独立验签或使用服务间双向 TLS。此实现按角色控制接口，不实现订单归属或行级隔离。

生产环境使用 HTTPS 和密钥管理服务。密钥、实际账号密码及签发的 Token 绝不写入 Git；本地环境变量由 `.env` 管理，数据库只保存 BCrypt 哈希。
