package com.aiagent.platform.voice;

/**
 * Builds the small, fixed set of TwiML response shapes this application ever needs to return
 * from a Twilio webhook -- deliberately not a general-purpose XML/TwiML library, since exactly
 * these five shapes cover the entire voice flow (see {@code VoiceWebhookController}). Escaping is
 * applied to every piece of dynamic text (spoken content, phone numbers) since TwiML is XML.
 */
final class TwiMLBuilder {

    private TwiMLBuilder() {
    }

    /** The core conversational turn: speak {@code sayText}, then listen for the next utterance via Twilio's own speech recognition, posting the transcript to {@code gatherActionUrl}. */
    static String sayAndGather(String sayText, String gatherActionUrl, String voiceId, String language) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response>"
                + say(sayText, voiceId, language)
                + "<Gather input=\"speech\" action=\"" + escape(gatherActionUrl) + "\" method=\"POST\" speechTimeout=\"auto\" language=\""
                + escape(language) + "\"/>"
                + "</Response>";
    }

    /** Speak a final message and hang up -- used for graceful call endings (max duration reached, voice-minute quota exhausted, no transfer number configured, normal goodbye). */
    static String sayAndHangup(String sayText, String voiceId, String language) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response>" + say(sayText, voiceId, language) + "<Hangup/></Response>";
    }

    /** Human handoff -- transfers the live call to {@code transferToPhone}. {@code transferToPhone} must already be a trusted, server-resolved number -- see {@code TelephonyProvider#transferCall}'s Javadoc. */
    static String sayAndDial(String sayText, String transferToPhone, String voiceId, String language) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response>" + say(sayText, voiceId, language) + dial(transferToPhone) + "</Response>";
    }

    static String dial(String transferToPhone) {
        return "<Dial>" + escape(transferToPhone) + "</Dial>";
    }

    /** A short wait-then-recheck loop, used while a {@code REQUIRE_APPROVAL} tool call is pending a human decision -- see {@code VoiceWebhookController}'s approval-wait endpoint. */
    static String pauseAndRedirect(String redirectUrl, int pauseSeconds) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response>"
                + "<Pause length=\"" + pauseSeconds + "\"/>"
                + "<Redirect method=\"POST\">" + escape(redirectUrl) + "</Redirect>"
                + "</Response>";
    }

    /** Speaks the safe, generic "this needs a moment" message, then enters the same wait-then-recheck loop as {@link #pauseAndRedirect} -- used the FIRST time a turn pauses for human approval. */
    static String sayPauseAndRedirect(String sayText, String redirectUrl, int pauseSeconds, String voiceId, String language) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response>"
                + say(sayText, voiceId, language)
                + "<Pause length=\"" + pauseSeconds + "\"/>"
                + "<Redirect method=\"POST\">" + escape(redirectUrl) + "</Redirect>"
                + "</Response>";
    }

    /** Real-Time Voice V2 -- hands the entire live call over to a bidirectional Twilio Media Stream at {@code streamUrl}; TwiML execution blocks here until the stream ends, so nothing after {@code <Connect>} ever runs for a realtime call (mirrors {@code <Gather>}'s "one verb, one webhook round trip" shape, just handed off to a WebSocket instead). {@code streamToken} is this application's own trust anchor for the WS connection -- see {@code RealtimeMediaStreamHandler}'s Javadoc. */
    static String connectStream(String streamUrl, String streamToken) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response>"
                + "<Connect><Stream url=\"" + escape(streamUrl) + "\">"
                + "<Parameter name=\"streamToken\" value=\"" + escape(streamToken) + "\"/>"
                + "</Stream></Connect>"
                + "</Response>";
    }

    static String reject() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response><Reject/></Response>";
    }

    private static String say(String text, String voiceId, String language) {
        StringBuilder attributes = new StringBuilder();
        if (voiceId != null && !voiceId.isBlank()) {
            attributes.append(" voice=\"").append(escape(voiceId)).append('"');
        }
        if (language != null && !language.isBlank()) {
            attributes.append(" language=\"").append(escape(language)).append('"');
        }
        return "<Say" + attributes + ">" + escape(text) + "</Say>";
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
