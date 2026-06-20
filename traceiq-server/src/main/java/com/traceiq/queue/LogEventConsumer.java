package com.traceiq.queue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.traceiq.contract.LogEvent;
import com.traceiq.service.TraceBufferService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class LogEventConsumer {

    private final TraceBufferService traceBuffer;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "${traceiq.kafka.topic}", groupId = "traceiq-server", concurrency = "3")
    public void consume(ConsumerRecord<String, String> record, Acknowledgment ack) {
        try {
            LogEvent event = objectMapper.readValue(record.value(), LogEvent.class);
            traceBuffer.add(event);
        } catch (Exception e) {
            log.error("Failed to deserialize LogEvent from topic={} partition={} offset={}, }", record.topic(), record.partition(), record.offset(), e);
        } finally {
            ack.acknowledge();
        }
    }
}
