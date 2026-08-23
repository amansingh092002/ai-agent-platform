package com.aiagent.platform.widget;

/**
 * Thrown when a widget has a configured {@code allowedOrigins} allowlist and the caller's
 * {@code Origin} header isn't on it. Unlike {@link WidgetNotFoundException}, this deliberately
 * does NOT hide existence: an owner who configured this restriction expects a clear, actionable
 * signal when testing from an unauthorized domain, not an indistinguishable-from-404 dead end.
 * The message itself still reveals nothing about the organization/agent.
 */
public class WidgetOriginNotAllowedException extends RuntimeException {

    public WidgetOriginNotAllowedException() {
        super("This origin is not permitted to use this widget");
    }
}
