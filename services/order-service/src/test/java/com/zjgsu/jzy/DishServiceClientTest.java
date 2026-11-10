package com.zjgsu.jzy;

import com.zjgsu.jzy.client.DishServiceClient;
import com.zjgsu.jzy.client.MenuFeign;
import com.zjgsu.jzy.dto.DishResponse;
import com.zjgsu.jzy.exception.NotFoundException;
import com.zjgsu.jzy.exception.ServiceUnavailableException;
import feign.FeignException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class DishServiceClientTest {
    private final MenuFeign menu = mock(MenuFeign.class);
    private final DishServiceClient client = new DishServiceClient(menu);

    @Test
    void returnsDishFromFeign() {
        var dish = new DishResponse("d1", "Dish", "Lunch", new BigDecimal("28"), true);
        when(menu.findDish("d1")).thenReturn(ResponseEntity.ok()
                .header("X-Menu-Instance", "menu-a").body(dish));
        assertThat(client.getDish("d1")).isEqualTo(dish);
    }

    @Test
    void preservesMissingDish() {
        mockFailure(404);
        assertThatThrownBy(() -> client.getDish("d1")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void rejectsUnavailableDependencyWithoutRetry() {
        mockFailure(503);
        assertThatThrownBy(() -> client.getDish("d1")).isInstanceOf(ServiceUnavailableException.class);
        verify(menu, times(1)).findDish("d1");
    }

    @Test
    void rejectsMissingResponseBody() {
        when(menu.findDish("d1")).thenReturn(ResponseEntity.ok().build());
        assertThatThrownBy(() -> client.getDish("d1")).isInstanceOf(ServiceUnavailableException.class);
    }

    private void mockFailure(int status) {
        var failure = mock(FeignException.class);
        when(failure.status()).thenReturn(status);
        when(menu.findDish("d1")).thenThrow(failure);
    }
}
