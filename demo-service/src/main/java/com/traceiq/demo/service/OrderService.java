package com.traceiq.demo.service;

import com.traceiq.demo.domain.Order;
import com.traceiq.demo.repository.OrderRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.NoSuchElementException;

@Service
public class OrderService {

    private final OrderRepository orderRepository;

    public OrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    /**
     * Intentionally throws NoSuchElementException when orderId is not found.
     * Used to generate a traceable error scenario.
     */
    public Order placeOrder(String orderId, String userId, BigDecimal amountUsd) {
        // This will throw NoSuchElementException if not found
        Order existing = orderRepository.findById(orderId).get();
        existing.setStatus("PLACED");
        return orderRepository.save(existing);
    }

    /**
     * Intentionally divides by zero to produce ArithmeticException.
     */
    public int boom(String id) {
        int value = 100;
        int divisor = 0;
        // TIQ-DECISION: intentional divide-by-zero for demo error scenario
        return value / divisor;
    }
}
