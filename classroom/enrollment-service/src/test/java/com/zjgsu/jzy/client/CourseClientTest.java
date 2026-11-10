package com.zjgsu.jzy.client;

import feign.FeignException;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class CourseClientTest {
    private final CourseFeign courses = mock(CourseFeign.class);
    private final StudentFeign students = mock(StudentFeign.class);
    private final CourseClient client = new CourseClient(courses, students);

    @Test
    void delegatesBothSeatWrites() {
        client.reserve("course-1");
        client.release("course-1");
        verify(courses).reserve("course-1");
        verify(courses).release("course-1");
    }

    @Test
    void failedSeatWriteIs503WithoutAnotherAttempt() {
        var failure = mock(FeignException.class);
        when(failure.status()).thenReturn(503);
        doThrow(failure).when(courses).reserve("course-1");

        assertThatThrownBy(() -> client.reserve("course-1"))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode().value()).isEqualTo(503));
        verify(courses, times(1)).reserve("course-1");
    }
}
