package net.daywar.account.web;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.read.ListAppender;
import co.elastic.logging.logback.EcsEncoder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

/** Unexpected exceptions: stack frames and class names are logged, no exception message ever is. */
class GlobalExceptionHandlerLoggingTest {

    private static final String SECRET = "hunter2-player@example.com-eyJhbGciOiJFUzI1NiJ9";

    private final Logger logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attach() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(appender);
        MDC.clear();
    }

    @Test
    void stackTraceIsLoggedWithoutAnyExceptionMessage() throws Exception {
        MDC.put("trace.id", "req-12345678");
        IllegalStateException ex = failingCall();

        int status = new GlobalExceptionHandler().handleUnknown(ex).getStatusCode().value();

        assertThat(status).isEqualTo(500);
        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.get(0);
        assertThat(event.getLevel()).isEqualTo(Level.ERROR);
        assertThat(event.getFormattedMessage()).isEqualTo("unhandled_exception type=java.lang.IllegalStateException");

        // Every proxy in the cause / suppressed tree keeps its class and frames but hides its message.
        List<IThrowableProxy> all = new ArrayList<>();
        collect(event.getThrowableProxy(), all);
        assertThat(all).extracting(IThrowableProxy::getClassName).containsExactly(
                "java.lang.IllegalStateException", "java.lang.IllegalArgumentException", "java.sql.SQLException",
                "java.lang.RuntimeException");
        assertThat(all).allSatisfy(p -> assertThat(p.getMessage()).isEqualTo(RedactedErrorLog.REDACTED));
        assertThat(frames(event.getThrowableProxy())).anyMatch(f -> f.startsWith("net.daywar.account."));

        // Plain console pattern (Spring Boot default ends with the throwable).
        PatternLayout plain = new PatternLayout();
        plain.setContext(logger.getLoggerContext());
        plain.setPattern("%-5level %logger : %m%n%wEx");
        plain.start();
        String plainText = plain.doLayout(event);
        assertThat(plainText).doesNotContain(SECRET).doesNotContain("hunter2")
                .contains("java.lang.IllegalStateException: " + RedactedErrorLog.REDACTED)
                .contains("Caused by: java.sql.SQLException: " + RedactedErrorLog.REDACTED)
                .contains("at net.daywar.account.web.GlobalExceptionHandlerLoggingTest");

        // ECS JSON (LOG_FORMAT=ecs).
        EcsEncoder ecs = new EcsEncoder();
        ecs.setContext(logger.getLoggerContext());
        ecs.setServiceName("daywar-account");
        ecs.start();
        String line = new String(ecs.encode(event), StandardCharsets.UTF_8);
        assertThat(line).doesNotContain(SECRET).doesNotContain("hunter2").endsWith("\n");
        assertThat(line.trim()).doesNotContain("\n");
        JsonNode json = new ObjectMapper().readTree(line);
        assertThat(json.path("log.level").asText()).isEqualTo("ERROR");
        assertThat(json.path("service.name").asText()).isEqualTo("daywar-account");
        assertThat(json.path("trace.id").asText()).isEqualTo("req-12345678");
        assertThat(json.path("error.type").asText()).isEqualTo("java.lang.IllegalStateException");
        assertThat(json.path("error.message").asText()).isEqualTo(RedactedErrorLog.REDACTED);
        assertThat(json.path("error.stack_trace").asText())
                .contains("at net.daywar.account.web.GlobalExceptionHandlerLoggingTest")
                .contains("Caused by: java.lang.IllegalArgumentException");
    }

    @Test
    void exceptionWithoutMessageStaysWithoutMessage() {
        new GlobalExceptionHandler().handleUnknown(new NullPointerException());

        IThrowableProxy proxy = appender.list.get(0).getThrowableProxy();
        assertThat(proxy.getClassName()).isEqualTo("java.lang.NullPointerException");
        assertThat(proxy.getMessage()).isNull();
    }

    private static IllegalStateException failingCall() {
        try {
            try {
                throw new SQLException("duplicate key value (email)=(" + SECRET + ")");
            } catch (SQLException sql) {
                throw new IllegalArgumentException("bad value " + SECRET, sql);
            }
        } catch (IllegalArgumentException iae) {
            IllegalStateException top = new IllegalStateException("could not save " + SECRET, iae);
            top.addSuppressed(new RuntimeException("cleanup " + SECRET));
            return top;
        }
    }

    private static void collect(IThrowableProxy p, List<IThrowableProxy> out) {
        if (p == null) {
            return;
        }
        out.add(p);
        collect(p.getCause(), out);
        for (IThrowableProxy s : p.getSuppressed()) {
            collect(s, out);
        }
    }

    private static List<String> frames(IThrowableProxy p) {
        List<String> out = new ArrayList<>();
        for (StackTraceElementProxy step : p.getStackTraceElementProxyArray()) {
            out.add(step.getStackTraceElement().getClassName());
        }
        return out;
    }
}
