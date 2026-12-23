package com.aerotally.common.core.config;

import com.aerotally.common.core.error.GlobalExceptionHandler;
import com.aerotally.common.core.trace.TraceIdFilter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Import;

/**
 * Registers the shared API envelope exception handler and trace filter for servlet services.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Import({TraceIdFilter.class, GlobalExceptionHandler.class})
public class CommonCoreAutoConfiguration {
}
