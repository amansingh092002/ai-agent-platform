package com.aiagent.platform.journey;

/** Section 39/40 -- {@code FIXED} is the default and preserves Phase Q's exact original behavior (preferred channel, then configured fallbacks, first eligible wins) for every existing journey. {@code SMART} additionally ranks the already-eligible candidates via {@code SmartChannelSelector} -- it never expands which channels are eligible, only which of the eligible ones is chosen first. */
public enum ChannelSelectionMode {
    FIXED,
    SMART
}
