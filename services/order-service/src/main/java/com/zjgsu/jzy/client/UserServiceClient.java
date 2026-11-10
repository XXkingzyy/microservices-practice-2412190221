package com.zjgsu.jzy.client;

import com.zjgsu.jzy.dto.CustomerResponse;
import com.zjgsu.jzy.exception.NotFoundException;
import com.zjgsu.jzy.exception.ServiceUnavailableException;
import feign.FeignException;
import org.springframework.stereotype.Component;

@Component
public class UserServiceClient {
    private final CustomerFeign customers;

    public UserServiceClient(CustomerFeign customers) {
        this.customers = customers;
    }

    public CustomerResponse getCustomer(String customerId) {
        try {
            var customer = customers.findCustomer(customerId);
            if (customer == null) {
                throw new ServiceUnavailableException("user-service 返回空顾客");
            }
            return customer;
        } catch (FeignException e) {
            if (e.status() == 404) {
                throw new NotFoundException("顾客不存在: " + customerId);
            }
            throw new ServiceUnavailableException("user-service 不可用: 顾客校验失败");
        }
    }
}
