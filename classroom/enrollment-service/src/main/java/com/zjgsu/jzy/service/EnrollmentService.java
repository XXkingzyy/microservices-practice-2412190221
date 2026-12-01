package com.zjgsu.jzy.service;

import com.zjgsu.jzy.messaging.EnrollmentCreated;
import org.springframework.context.ApplicationEventPublisher;

import com.zjgsu.jzy.client.CourseClient;
import com.zjgsu.jzy.config.EnrollmentSettings;
import com.zjgsu.jzy.exception.ConflictException;
import com.zjgsu.jzy.exception.NotFoundException;
import com.zjgsu.jzy.model.Enrollment;
import com.zjgsu.jzy.model.EnrollmentStatus;
import com.zjgsu.jzy.repository.EnrollmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 选课业务逻辑（核心规则全部写在这里，不放到 Controller）
 */
@Service
public class EnrollmentService {
    private final ApplicationEventPublisher events;
    private static final Logger log = LoggerFactory.getLogger(EnrollmentService.class);

    private final EnrollmentRepository enrollmentRepository;
    private final CourseClient client;
    private final EnrollmentSettings settings;

    public EnrollmentService(EnrollmentRepository repository, CourseClient client, EnrollmentSettings settings,
                             ApplicationEventPublisher events) {
        this.events = events;
        this.enrollmentRepository = repository;
        this.client = client;
        this.settings = settings;
    }

    /**
     * 选课：依次检查学生存在 → 课程存在 → 未重复选 → 课程未满 → 创建记录并加人数
     */
    @Transactional
    public Enrollment enroll(String studentId, String courseId) {
        client.checkStudent(studentId);
        client.checkCourse(courseId);
        // 2. 检查是否已选同一门课
        if (enrollmentRepository.existsByStudentIdAndCourseId(studentId, courseId)) {
            throw new ConflictException("学生已选该课程: " + courseId);
        }

        client.reserve(courseId);
        Enrollment enrollment = new Enrollment(
                UUID.randomUUID().toString(),
                studentId, courseId,
                Instant.now(), EnrollmentStatus.ACTIVE);
        var saved = enrollmentRepository.save(enrollment);
        checkCapacityWarning(courseId);
        events.publishEvent(new EnrollmentCreated(UUID.randomUUID().toString(), EnrollmentCreated.TYPE,
            saved.getId(), saved.getStudentId(), saved.getCourseId(), saved.getEnrolledAt()));
        return saved;
    }

    private void checkCapacityWarning(String courseId) {
        try {
            var capacity = client.capacity(courseId);
            double threshold = settings.warningThreshold();
            if (capacity.capacity() > 0) {
                boolean warning = (double) capacity.enrolled() / capacity.capacity() >= threshold;
                log.info("course={} enrollment={}/{} threshold={} warning={}",
                        courseId, capacity.enrolled(), capacity.capacity(), threshold, warning);
                if (warning) {
                    log.warn("Capacity warning for course {}", courseId);
                }
            }
        } catch (RuntimeException e) {
            log.warn("Capacity check failed for course {} ({})", courseId, e.getClass().getSimpleName());
        }
    }

    /**
     * 退课：删除记录，课程人数减一
     */
    @Transactional
    public void withdraw(String enrollmentId) {
        Enrollment enrollment = enrollmentRepository.findById(enrollmentId)
                .orElseThrow(() -> new NotFoundException("选课记录不存在: " + enrollmentId));
        client.release(enrollment.getCourseId());
        enrollmentRepository.delete(enrollment);
    }

    public List<Enrollment> findByStudentId(String studentId) {
        return enrollmentRepository.findByStudentId(studentId);
    }
}
