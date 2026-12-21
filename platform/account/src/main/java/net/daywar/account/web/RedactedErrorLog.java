package net.daywar.account.web;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.classic.spi.ThrowableProxy;
import org.slf4j.Logger;

/**
 * Logs an exception at ERROR with its class names and stack frames but without any exception message. Messages of
 * driver / framework exceptions may echo request values (passwords, tokens, email addresses), the frames never do.
 *
 * <p>The event carries a throwable proxy whose message, and the message of every cause and suppressed exception, is
 * replaced by {@link #REDACTED}. Both the plain console pattern and the ECS encoder read class name, message and frames
 * through the proxy, so the original text never reaches any appender, while {@code error.type} keeps the real class.
 */
final class RedactedErrorLog {

    static final String REDACTED = "[message redacted]";

    private static final String FQCN = RedactedErrorLog.class.getName();

    private RedactedErrorLog() {
    }

    /** {@code message} is an SLF4J pattern; {@code args} must never contain request values. */
    static void error(Logger log, Throwable ex, String message, Object... args) {
        if (!(log instanceof ch.qos.logback.classic.Logger logback)) {
            // Not backed by logback (never the case in this service): fall back to the class name only.
            log.error(message + " type={}", append(args, ex.getClass().getName()));
            return;
        }
        if (!logback.isErrorEnabled()) {
            return;
        }
        IThrowableProxy redacted = new Proxy(new ThrowableProxy(ex));
        // LoggingEvent.setThrowableProxy only takes the concrete ThrowableProxy (which exposes the original
        // throwable), so the redacted proxy is returned by an override instead.
        LoggingEvent event = new LoggingEvent(FQCN, logback, Level.ERROR, message, null, args) {
            @Override
            public IThrowableProxy getThrowableProxy() {
                return redacted;
            }
        };
        logback.callAppenders(event);
    }

    private static Object[] append(Object[] args, Object last) {
        Object[] out = new Object[args.length + 1];
        System.arraycopy(args, 0, out, 0, args.length);
        out[args.length] = last;
        return out;
    }

    /** Delegating proxy that hides messages along the whole cause / suppressed tree. */
    private record Proxy(IThrowableProxy delegate) implements IThrowableProxy {

        static IThrowableProxy wrap(IThrowableProxy p) {
            return p == null ? null : new Proxy(p);
        }

        @Override
        public String getMessage() {
            return delegate.getMessage() == null ? null : REDACTED;
        }

        @Override
        public String getClassName() {
            return delegate.getClassName();
        }

        @Override
        public StackTraceElementProxy[] getStackTraceElementProxyArray() {
            return delegate.getStackTraceElementProxyArray();
        }

        @Override
        public int getCommonFrames() {
            return delegate.getCommonFrames();
        }

        @Override
        public IThrowableProxy getCause() {
            return wrap(delegate.getCause());
        }

        @Override
        public IThrowableProxy[] getSuppressed() {
            IThrowableProxy[] suppressed = delegate.getSuppressed();
            if (suppressed == null) {
                return null;
            }
            IThrowableProxy[] out = new IThrowableProxy[suppressed.length];
            for (int i = 0; i < suppressed.length; i++) {
                out[i] = wrap(suppressed[i]);
            }
            return out;
        }

        @Override
        public boolean isCyclic() {
            return delegate.isCyclic();
        }
    }
}
