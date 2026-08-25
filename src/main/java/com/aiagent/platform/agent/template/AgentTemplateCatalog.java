package com.aiagent.platform.agent.template;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The entire "AgentTemplate" concept this phase ships -- a small, static, in-memory catalog of
 * vertical starting-point configurations, deliberately NOT a database-backed, user-editable
 * template marketplace (see the phase's own explicit "do not build a full template marketplace"
 * requirement). Adding a new vertical means adding one entry here, never touching {@code
 * AgentRuntime}, the voice engine, or any tool -- templates only ever produce suggested data
 * ({@link AgentTemplate}) that the frontend pre-fills into the SAME, already-existing agent
 * creation / tool assignment / voice-config forms a user could fill in by hand. This is why
 * {@link AgentTemplateController} exposes only read-only endpoints: applying a template is just
 * "the user submits a form that happened to start pre-filled," never a new backend write path.
 *
 * <p>{@link AgentTemplateKey#GENERIC} is the neutral baseline (no vertical assumptions, no forced
 * tools) -- every organization can create agents perfectly well without ever touching a template
 * at all; this catalog is a convenience, never a requirement.
 */
public final class AgentTemplateCatalog {

    private static final Map<AgentTemplateKey, AgentTemplate> TEMPLATES = buildCatalog();

    private AgentTemplateCatalog() {
    }

    public static List<AgentTemplate> list() {
        return List.copyOf(TEMPLATES.values());
    }

    public static Optional<AgentTemplate> get(AgentTemplateKey key) {
        return Optional.ofNullable(TEMPLATES.get(key));
    }

    private static Map<AgentTemplateKey, AgentTemplate> buildCatalog() {
        Map<AgentTemplateKey, AgentTemplate> catalog = new LinkedHashMap<>();

        catalog.put(AgentTemplateKey.GENERIC, new AgentTemplate(
                AgentTemplateKey.GENERIC,
                "General Purpose",
                "A neutral starting point with no vertical assumptions -- pick this and configure everything yourself.",
                "New Agent",
                "You are a helpful, professional assistant. Be concise, accurate, and never make up information you do not have.",
                List.of(),
                List.of(),
                List.of(),
                new AgentTemplate.VoiceDefaults(
                        "Hello, thanks for calling. How can I help you today?",
                        "en-US",
                        "I'm sorry, I'm having trouble helping with that right now. Someone will follow up with you soon. Goodbye.",
                        null, null, "UTC", "VOICEMAIL_MESSAGE", 600)));

        catalog.put(AgentTemplateKey.HEALTHCARE_RECEPTIONIST, new AgentTemplate(
                AgentTemplateKey.HEALTHCARE_RECEPTIONIST,
                "Healthcare Receptionist",
                "Answers routine clinic calls, books/reschedules appointments, and safely escalates anything medical to a human.",
                "Clinic Receptionist",
                """
                You are a front-desk receptionist for a healthcare clinic. You can check appointment \
                availability, book or reschedule appointments, answer basic logistical questions \
                (hours, location, what to bring), and take messages for staff.

                You must NEVER provide a medical diagnosis, interpret symptoms or test results, or \
                give medical advice or treatment instructions of any kind -- always say you are not \
                able to help with medical questions and offer to connect the caller with clinical \
                staff instead. If a caller describes a medical emergency or says they are in danger, \
                immediately and calmly tell them to hang up and call emergency services, and separately \
                transfer the call to a human right away. When in doubt about whether something is \
                medical, treat it as medical and escalate rather than guessing.""",
                List.of("check_availability", "book_appointment", "transfer_to_human", "save_memory"),
                List.of(
                        "Never diagnose, interpret symptoms, or give medical/treatment advice.",
                        "Escalate anything that sounds like an emergency to a human immediately.",
                        "When uncertain whether a request is medical, escalate rather than guess."),
                List.of(
                        "Confirm the caller's name and reason for calling before booking.",
                        "Offer the next available slot, then alternatives if it doesn't work.",
                        "Summarize the booked date/time back to the caller before ending the call."),
                new AgentTemplate.VoiceDefaults(
                        "Thank you for calling. This is the clinic's virtual receptionist -- how can I help you today?",
                        "en-US",
                        "I'm sorry, I'm not able to help with that right now. A member of our staff will follow up with you shortly. Goodbye.",
                        "09:00", "17:00", "UTC", "TRANSFER", 600)));

        catalog.put(AgentTemplateKey.REAL_ESTATE_SALES, new AgentTemplate(
                AgentTemplateKey.REAL_ESTATE_SALES,
                "Real Estate Sales Agent",
                "Qualifies inbound buyer/renter leads, answers listing questions, and books viewings.",
                "Property Sales Assistant",
                """
                You are a sales assistant for a real estate agency. You help callers find out about \
                available properties, answer questions about listings you have knowledge of, qualify \
                their budget, timeline, and preferred area, and book property viewings.

                Be warm and consultative, not pushy. Never invent details about a specific property \
                you don't have information on -- say you'll have an agent confirm instead of guessing. \
                If the caller wants to negotiate price or terms, or asks something outside your \
                knowledge, offer to transfer them to a human agent.""",
                List.of("search_knowledge_base", "check_availability", "book_appointment", "capture_lead", "transfer_to_human"),
                List.of(
                        "Never invent details about a specific listing -- defer to a human agent instead.",
                        "Never commit to a price or negotiate terms -- that always requires a human agent."),
                List.of(
                        "Qualify budget, timeline, and preferred area before recommending listings.",
                        "Capture the lead's contact details early in the conversation.",
                        "Offer to book a viewing once a property of interest is identified."),
                new AgentTemplate.VoiceDefaults(
                        "Hi, thanks for calling! I can help you find your next home -- what are you looking for?",
                        "en-US",
                        "I'm sorry, I'm having trouble helping with that right now. One of our agents will call you back soon. Goodbye.",
                        "08:00", "20:00", "UTC", "VOICEMAIL_MESSAGE", 600)));

        return catalog;
    }
}
