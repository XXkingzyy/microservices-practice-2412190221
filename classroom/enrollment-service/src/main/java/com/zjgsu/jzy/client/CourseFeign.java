package com.zjgsu.jzy.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

@FeignClient(name = "course-service")
public interface CourseFeign {
    @GetMapping("/api/courses/{id}")
    Capacity checkCourse(@PathVariable("id") String id);

    record Capacity(int capacity, int enrolled) {}

    @PostMapping("/api/courses/{id}/reserve")
    void reserve(@PathVariable("id") String id);

    @PostMapping("/api/courses/{id}/release")
    void release(@PathVariable("id") String id);
}
