package com.zjgsu.jzy.client;

import com.zjgsu.jzy.dto.CustomerResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "user-service")
public interface CustomerFeign {
    @GetMapping("/api/customers/{id}")
    CustomerResponse findCustomer(@PathVariable("id") String id);
}
