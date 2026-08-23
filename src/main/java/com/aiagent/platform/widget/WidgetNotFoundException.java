package com.aiagent.platform.widget;

/**
 * Thrown when a public widget id doesn't exist, or exists but the widget is currently disabled
 * -- indistinguishable, by design (same "hide existence" convention as {@code
 * AgentNotFoundException}/{@code ConversationNotFoundException}): an anonymous caller must never
 * be able to tell "no such widget" apart from "that widget's owner turned it off."
 */
public class WidgetNotFoundException extends RuntimeException {

    public WidgetNotFoundException() {
        super("Widget not found");
    }
}
