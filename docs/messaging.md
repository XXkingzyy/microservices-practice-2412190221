# 异步消息设计

参考[第 11 周课件《异步消息通信》](https://ms.26459233.xyz/slides/slides/11/)，将课件的 Todo 通知模式用于下单：订单服务负责写入订单，用户服务负责生成通知，订单服务无需同步调用通知服务。已有顾客、菜品校验仍在订单事务中完成。

| 领域事件 | 生产者 | 消费者 | Topic Exchange | Queue | Routing Key |
| --- | --- | --- | --- | --- | --- |
| `OrderCreated` | order-service | user-service | `food.events` | `food.order.notification` | `order.created.v1` |
| `EnrollmentCreated` | enrollment-service | classroom-notification-service（复用 student-service 工程） | `classroom.events` | `classroom.enrollment.notification` | `enrollment.created.v1` |

订单消息示例（虚构 ID）：

```json
{
  "eventId": "b160dc4b-5371-4127-984c-a6c30ba7d064",
  "eventType": "order.created.v1",
  "orderId": "1d01f047-804f-4031-97ef-39cc1c95a678",
  "customerId": "6ca742ee-f9c6-4dcb-a996-94770cde24ae",
  "occurredAt": "2026-11-30T08:00:00Z"
}
```

选课事件字段为 `eventId`、`eventType`、`enrollmentId`、`studentId`、`courseId`、`occurredAt`。消息不包含姓名、联系方式、密码或令牌。

生产者在事务提交后发送持久化 JSON，并等待至多 3 秒确认 Broker 接收及路由；失败记 `PUBLISH_FAILED`。该确认不表示消费者处理完成。消费者将通知写入自己的数据库，监听方法正常返回后确认消息；通过事件 ID 和业务 ID 的唯一约束去重。无法处理的消息记 `CONSUME_FAILED`，禁用重入队，转入各业务队列的 `.dlq`。生产端没有持久化发件箱，进程在订单提交后、发出消息前崩溃时可能丢失事件；不能承诺端到端恰好一次。

通知结果通过现有网关转发（需要 JWT）：

- `GET /api/customers/{customerId}/order-notifications/{orderId}`
- `GET /api/students/{studentId}/enrollment-notifications/{enrollmentId}`

通知尚未生成或 ID 不匹配时返回 404；对应消息消费入库后返回 200 和事件 JSON。这两个接口沿用课程项目的角色权限规则，尚未将登录账号绑定到顾客或学生记录，因此只用于实验环境。
