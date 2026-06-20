package com.traceiq.demo.controller;

import com.traceiq.demo.domain.Order;
import com.traceiq.demo.service.OrderService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<?> placeOrder(@RequestBody Map<String, Object> body) {
        String orderId = (String) body.get("orderId");
        String userId = (String) body.get("userId");
        Object amountObj = body.get("amountUsd");
        BigDecimal amountUsd = amountObj != null ? new BigDecimal(amountObj.toString()) : BigDecimal.ZERO;

        try {
            Order order = orderService.placeOrder(orderId, userId, amountUsd);
            return ResponseEntity.ok(order);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/{id}/boom")
    public ResponseEntity<?> boom(@PathVariable String id) {
        try {
            int result = orderService.boom(id);
            return ResponseEntity.ok(Map.of("result", result));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }
}
