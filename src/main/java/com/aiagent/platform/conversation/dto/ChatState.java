package com.aiagent.platform.conversation.dto;

/** Application-level outcome of one chat turn -- see {@link ChatResponse}. Never overloads normal assistant text with an approval-pending signal; the client branches on this field instead. */
public enum ChatState {
    COMPLETED,
    APPROVAL_REQUIRED,
    FAILED
}
