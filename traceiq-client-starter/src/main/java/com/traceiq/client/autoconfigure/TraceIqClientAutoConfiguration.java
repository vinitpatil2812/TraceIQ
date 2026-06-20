package com.traceiq.client.autoconfigure;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import com.traceiq.client.*;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;

/**
 * Auto-configuration for the TraceIQ client starter.
 * Registers TraceIdFilter, TraceAspect, DataSourceProxyConfig, and attaches the Kafka appender.
 */
@Configuration
@EnableConfigurationProperties(TraceIqClientProperties.class)
public class TraceIqClientAutoConfiguration {

    private final TraceIqClientProperties props;

    public TraceIqClientAutoConfiguration(TraceIqClientProperties props) {
        this.props = props;
    }

    @Bean
    public TraceIdFilter traceIdFilter() {
        return new TraceIdFilter();
    }

    @Bean
    @ConditionalOnClass(name = "org.aspectj.lang.annotation.Aspect")
    public TraceAspect traceAspect() {
        return new TraceAspect(props.getTracePackages());
    }

    @Bean
    @ConditionalOnClass(name = "net.ttddyy.dsproxy.support.ProxyDataSourceBuilder")
    public DataSourceProxyConfig dataSourceProxyConfig() {
        return new DataSourceProxyConfig();
    }

    /**
     * Attaches the Kafka appender to the root Logback logger after the app is ready.
     * TIQ-DECISION: using ApplicationReadyEvent so we attach after all beans are wired;
     * ensures bootstrapServers etc are fully resolved from environment.
     */
    @Bean
    public ApplicationListener<ApplicationReadyEvent> kafkaAppenderAttacher() {
        return event -> {
            try {
                LoggerContext ctx = (LoggerContext) LoggerFactory.getILoggerFactory();
                Logger rootLogger = ctx.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);

                // Avoid duplicate appender registration on context refresh
                if (rootLogger.getAppender("TRACEIQ_KAFKA") != null) return;

                TraceIqKafkaAppender appender = new TraceIqKafkaAppender();
                appender.setName("TRACEIQ_KAFKA");
                appender.setContext(ctx);
                appender.setBootstrapServers(props.getKafkaBootstrap());
                appender.setTopic(props.getTopic());
                appender.setServiceName(props.getServiceName());
                appender.setEnvironment(props.getEnvironment());
                appender.setShipUntraced(props.isShipUntraced());
                appender.start();

                rootLogger.addAppender(appender);
            } catch (Exception e) {
                // Never fail startup due to tracing setup
                org.slf4j.LoggerFactory.getLogger(TraceIqClientAutoConfiguration.class)
                        .warn("Failed to attach TraceIQ Kafka appender: {}", e.getMessage());
            }
        };
    }
}
