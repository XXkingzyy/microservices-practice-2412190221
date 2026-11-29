package com.zjgsu.jzy.client;

import com.zjgsu.jzy.exception.ConflictException;
import com.zjgsu.jzy.exception.NotFoundException;
import feign.FeignException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class CourseClient {
    private final CourseFeign courses;
    private final StudentFeign students;

    public CourseClient(CourseFeign courses, StudentFeign students) {
        this.courses = courses;
        this.students = students;
    }

    public void checkStudent(String id) {
        call("student-service", "查询学生", () -> students.checkStudent(id));
    }

    public void checkCourse(String id) {
        call("course-service", "查询课程", () -> courses.checkCourse(id));
    }

    public CourseFeign.Capacity capacity(String id) {
        return courses.checkCourse(id);
    }

    public void reserve(String id) {
        call("course-service", "占用名额", () -> courses.reserve(id));
    }

    public void release(String id) {
        call("course-service", "释放名额", () -> courses.release(id));
    }

    private void call(String service, String operation, Runnable request) {
        try {
            request.run();
        } catch (FeignException e) {
            if (e.status() == 404) {
                throw new NotFoundException(operation + "失败: 资源不存在");
            }
            if (e.status() == 409) {
                throw new ConflictException(operation + "失败: 课程名额冲突");
            }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    service + " 不可用: " + operation + "失败");
        }
    }
}
