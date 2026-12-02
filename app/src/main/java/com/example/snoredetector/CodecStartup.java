package com.example.snoredetector;

import java.io.IOException;

/** One fresh decoder after a failed start. Suppliers release the failed native instance before returning. */
final class CodecStartup {
    interface Open<T> { T start(String name) throws IOException; }

    static <T> T open(String first, String alternate, Open<T> open, Runnable check) throws IOException {
        try { return open.start(first); }
        catch (IOException initial) {
            check.run();
            try { return open.start(alternate == null ? first : alternate); }
            catch (IOException last) { last.addSuppressed(initial); throw last; }
        }
    }

    static String reason(Throwable error, String fallback) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? fallback : message.trim();
    }
}
