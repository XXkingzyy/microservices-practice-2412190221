package com.zjgsu.jzy.client;

import com.zjgsu.jzy.dto.DishResponse;
import com.zjgsu.jzy.exception.NotFoundException;
import com.zjgsu.jzy.exception.ServiceUnavailableException;
import feign.FeignException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class DishServiceClient {
    private static final Logger log = LoggerFactory.getLogger(DishServiceClient.class);
    private final MenuFeign menu;

    public DishServiceClient(MenuFeign menu) {
        this.menu = menu;
    }

    public DishResponse getDish(String dishId) {
        try {
            var response = menu.findDish(dishId);
            var dish = response.getBody();
            if (dish == null) {
                throw new ServiceUnavailableException("menu-service 返回空菜品");
            }
            log.info("Feign dish={} menu-instance={}", dishId, response.getHeaders().getFirst("X-Menu-Instance"));
            return dish;
        } catch (FeignException e) {
            if (e.status() == 404) {
                throw new NotFoundException("菜品不存在: " + dishId);
            }
            throw new ServiceUnavailableException("menu-service 不可用: 菜品校验失败");
        }
    }
}
