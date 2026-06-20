#!/bin/bash
echo "Firing NoSuchElementException (order not found)..."
for i in {1..5}; do
  curl -s -X POST http://localhost:8081/api/orders \
    -H "Content-Type: application/json" \
    -H "X-User-Id: u_42" \
    -d '{"orderId":"ORD-NONEXISTENT","amountUsd":99.99}' | jq .
  sleep 1
done

echo "Firing ArithmeticException (division by zero)..."
for i in {1..3}; do
  curl -s http://localhost:8081/api/orders/123/boom | jq .
  sleep 1
done
