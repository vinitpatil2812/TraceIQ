package com.traceiq.validator;

import com.traceiq.contract.LogEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class LogEventValidator {

    public boolean isValid(LogEvent event) {
        if (event.getTraceId() == null) {
            log.debug("Dropping untraced event — no traceId present");
            return false;
        }
        return true;
    }
}
