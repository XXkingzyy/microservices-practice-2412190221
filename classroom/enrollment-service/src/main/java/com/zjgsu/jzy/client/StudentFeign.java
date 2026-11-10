package com.zjgsu.jzy.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "student-service")
public interface StudentFeign {
    @GetMapping("/api/students/{id}")
    void checkStudent(@PathVariable("id") String id);
}
