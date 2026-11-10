# 第八周服务通信设计

订单服务在写入订单前，需要确认顾客存在、菜品可售并读取当前单价。顾客和菜单各自维护数据，订单库保存订单及菜品快照。调用是同步的，因为计价与是否允许下单都取决于响应。

```mermaid
sequenceDiagram
    participant C as 调用者
    participant O as order-service
    participant N as Nacos / LoadBalancer
    participant U as user-service
    participant M as menu-service（A 或 B）
    participant D as orderdb
    C->>O: POST /api/orders
    O->>N: 查询服务名对应的可用实例
    O->>U: Feign GET /api/customers/{id}
    U-->>O: 顾客 JSON
    loop 每条订单项
        O->>M: Feign GET /api/dishes/{id}
        M-->>O: 菜品 JSON + X-Menu-Instance
    end
    alt 全部校验通过
        O->>D: 保存订单与明细
        O-->>C: 201 + 订单 JSON
    else 资源缺失或依赖故障
        O-->>C: 404 / 409 / 503 + 错误 JSON
    end
```

| 调用方 | 被调用方 | 接口 | 用途 |
| --- | --- | --- | --- |
| order-service | user-service | GET /api/customers/{id} | 校验顾客 |
| order-service | menu-service | GET /api/dishes/{id} | 校验菜品并取价 |
| enrollment-service | student-service | GET /api/students/{id} | 校验学生 |
| enrollment-service | course-service | GET /api/courses/{id} | 校验课程 |
| enrollment-service | course-service | POST /api/courses/{id}/reserve | 占用名额后保存选课 |
| enrollment-service | course-service | POST /api/courses/{id}/release | 释放名额后删除选课 |

两个菜单容器使用同一服务名、Nacos 分组和 `menudb`，由 Spring Cloud LoadBalancer 选择实例。宿主机端口 8082 和 8182 分别映射到各容器的 8082。调用方从响应头读取实例标识并记录到日志。

连接和读取超时分别为 2 秒和 3 秒。Feign、LoadBalancer 和 Apache HTTP 客户端均禁用自动重试。选课占用或释放名额时，读取超时可能发生在课程服务已提交、响应尚未到达的时刻。此时远端写入结果未知，需要核对课程名额与选课记录。当前流程没有跨库原子事务，直接重放写请求可能造成重复增减。
