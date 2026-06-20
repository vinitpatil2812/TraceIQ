package com.traceiq.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.traceiq.contract.LogEventMarkers;
import net.ttddyy.dsproxy.ExecutionInfo;
import net.ttddyy.dsproxy.QueryInfo;
import net.ttddyy.dsproxy.listener.QueryExecutionListener;
import net.ttddyy.dsproxy.support.ProxyDataSourceBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.MarkerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wraps the DataSource in a datasource-proxy to emit TIQ_SQL markers for each SQL execution
 * when a traceId is present in the MDC.
 */
public class DataSourceProxyConfig implements BeanPostProcessor {

    private static final Logger log = LoggerFactory.getLogger(DataSourceProxyConfig.class);
    private final ObjectMapper mapper;

    public DataSourceProxyConfig() {
        this.mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (bean instanceof DataSource ds) {
            return ProxyDataSourceBuilder.create(ds)
                    .listener(new SqlTraceListener())
                    .build();
        }
        return bean;
    }

    private class SqlTraceListener implements QueryExecutionListener {

        @Override
        public void beforeQuery(ExecutionInfo executionInfo, List<QueryInfo> queryInfoList) {
            // no-op
        }

        @Override
        public void afterQuery(ExecutionInfo executionInfo, List<QueryInfo> queryInfoList) {
            try {
                String traceId = MDC.get("traceId");
                if (traceId == null) return;

                for (QueryInfo qi : queryInfoList) {
                    String rawSql = qi.getQuery();
                    // Normalize whitespace, truncate at 2000 chars
                    String sql = rawSql.replaceAll("\\s+", " ").trim();
                    if (sql.length() > 2000) sql = sql.substring(0, 2000) + "...";

                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("sql", sql);
                    payload.put("params", qi.getQueryArgsList());
                    payload.put("durationMs", executionInfo.getElapsedTime());
                    payload.put("rows", executionInfo.getResult());

                    log.debug(MarkerFactory.getMarker(LogEventMarkers.TIQ_SQL.name()),
                            mapper.writeValueAsString(payload));
                }
            } catch (Exception ignored) {
            }
        }
    }
}
