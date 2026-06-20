package com.traceiq.client;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.traceiq.contract.LogEvent;
import com.traceiq.contract.LogEventMarkers;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Logback appender that serializes ILoggingEvent → LogEvent JSON and ships it to Kafka.
 * Never throws into the logging path.
 */
public class TraceIqKafkaAppender extends AppenderBase<ILoggingEvent> {

    // TIQ-DECISION: static SEQ to preserve ordering across class reloads in the same JVM
    private static final AtomicLong SEQ = new AtomicLong(0);

    private String bootstrapServers = "localhost:9092";
    private String topic = "traceiq.logs.v1";
    private String serviceName = "unknown-service";
    private String environment = "DEV";
    private boolean shipUntraced = false;

    private KafkaProducer<String, String> producer;
    private final ObjectMapper mapper;

    public TraceIqKafkaAppender() {
        mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    @Override
    public void start() {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.ACKS_CONFIG, "1");
        props.put(ProducerConfig.LINGER_MS_CONFIG, "20");
        props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, "lz4");
        producer = new KafkaProducer<>(props);
        super.start();
    }

    @Override
    public void stop() {
        try {
            if (producer != null) {
                producer.close();
            }
        } catch (Exception ignored) {
        }
        super.stop();
    }

    @Override
    protected void append(ILoggingEvent event) {
        try {
            Map<String, String> mdc = event.getMDCPropertyMap();
            String traceId = mdc != null ? mdc.get("traceId") : null;
            String marker = resolveMarker(event);

            // Skip untraced events unless they carry a marker or shipUntraced is on
            if (!shipUntraced && traceId == null && marker == null) {
                return;
            }

            LogEvent logEvent = buildLogEvent(event, traceId, marker, mdc);
            String json = mapper.writeValueAsString(logEvent);

            producer.send(new ProducerRecord<>(topic, traceId, json));
        } catch (Exception ignored) {
            // Never propagate exceptions back into the logging path
        }
    }

    private String resolveMarker(ILoggingEvent event) {
        var markers = event.getMarkerList();
        if (markers == null || markers.isEmpty()) return null;
        String markerName = markers.get(0).getName();
        return LogEventMarkers.isKnown(markerName) ? markerName : null;
    }

    private LogEvent buildLogEvent(ILoggingEvent event, String traceId, String marker,
                                   Map<String, String> mdc) {
        String stackTrace = null;
        if (event.getThrowableProxy() != null) {
            stackTrace = ThrowableProxyUtil.asString(event.getThrowableProxy());
        }

        String methodName = null;
        Integer lineNumber = null;
        if (event.hasCallerData()) {
            StackTraceElement[] callerData = event.getCallerData();
            if (callerData != null && callerData.length > 0) {
                methodName = callerData[0].getMethodName();
                lineNumber = callerData[0].getLineNumber();
            }
        }

        // For marker events, message contains the structured JSON payload
        String structured = null;
        String message = event.getFormattedMessage();
        if (marker != null) {
            structured = message;
            message = marker;
        }

        return new LogEvent(
                traceId,
                serviceName,
                environment,
                Instant.ofEpochMilli(event.getTimeStamp()),
                SEQ.getAndIncrement(),
                event.getLevel().toString(),
                event.getLoggerName(),
                event.getThreadName(),
                methodName,
                lineNumber,
                message,
                stackTrace,
                mdc != null ? new HashMap<>(mdc) : null,
                marker,
                structured
        );
    }

    // --- Configuration setters (called by Logback XML config) ---

    public void setBootstrapServers(String bootstrapServers) {
        this.bootstrapServers = bootstrapServers;
    }

    public void setTopic(String topic) {
        this.topic = topic;
    }

    public void setServiceName(String serviceName) {
        this.serviceName = serviceName;
    }

    public void setEnvironment(String environment) {
        this.environment = environment;
    }

    public void setShipUntraced(boolean shipUntraced) {
        this.shipUntraced = shipUntraced;
    }

    public String getBootstrapServers() { return bootstrapServers; }
    public String getTopic() { return topic; }
    public String getServiceName() { return serviceName; }
    public String getEnvironment() { return environment; }
    public boolean isShipUntraced() { return shipUntraced; }
}
