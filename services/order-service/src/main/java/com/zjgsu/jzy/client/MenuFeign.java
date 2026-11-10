package com.zjgsu.jzy.client;

import com.zjgsu.jzy.dto.DishResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "menu-service")
public interface MenuFeign {
    @GetMapping("/api/dishes/{id}")
    ResponseEntity<DishResponse> findDish(@PathVariable("id") String id);
}
