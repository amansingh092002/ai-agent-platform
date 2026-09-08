package com.aiagent.platform.customer360;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.voice.DoNotCallEntryRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The one place a {@link CustomerChannelIdentity} (and, when needed, its owning {@link Customer})
 * is resolved or created -- see the phase's own explicit "do not blindly merge identities"
 * requirement, which this class exists to enforce centrally rather than leaving to callers.
 *
 * <p><strong>Trusted-match rule (the only automatic linking this class performs):</strong> a
 * BRAND NEW phone-native identity ({@code WHATSAPP}/{@code VOICE}, whose {@code externalIdentity}
 * IS the provider-verified phone number) is attached to an EXISTING {@link Customer} if, and only
 * if, this organization already has a {@link CustomerChannelIdentity#isVerified()} row on a
 * phone-native channel with the exact same normalized phone number -- e.g. a customer who called
 * in on Voice and later messages the same number on WhatsApp resolves to the same {@link
 * Customer}. Instagram and Web identities are never phone numbers and are therefore never
 * {@code verified}, never matched this way, and always get their own {@link Customer} unless a
 * future explicit linking action is added -- see {@link CustomerChannelIdentity}'s Javadoc for
 * why (no name/email/company/LLM-guess matching, ever).
 */
@Service
public class CustomerIdentityService {

    private static final List<ConversationChannel> PHONE_NATIVE_CHANNELS = List.of(ConversationChannel.WHATSAPP, ConversationChannel.VOICE);
    private static final Pattern NON_DIGIT = Pattern.compile("[^0-9+]");

    private final CustomerRepository customerRepository;
    private final CustomerChannelIdentityRepository identityRepository;
    private final DoNotCallEntryRepository doNotCallEntryRepository;
    private final TransactionTemplate transactionTemplate;

    public CustomerIdentityService(
            CustomerRepository customerRepository,
            CustomerChannelIdentityRepository identityRepository,
            DoNotCallEntryRepository doNotCallEntryRepository,
            PlatformTransactionManager transactionManager) {
        this.customerRepository = customerRepository;
        this.identityRepository = identityRepository;
        this.doNotCallEntryRepository = doNotCallEntryRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** {@code externalIdentity} must already be the platform-trusted value for this channel (a provider-verified phone, an IGSID, a web visitor token) -- never anything from message content or LLM output. Idempotent: resolving the same (organization, channel, identity) twice returns the same row. */
    public CustomerChannelIdentity resolveOrCreateChannelIdentity(
            UUID organizationId, ConversationChannel channel, String externalIdentity, boolean verified) {
        return transactionTemplate.execute(status -> {
            Optional<CustomerChannelIdentity> existing =
                    identityRepository.findByOrganizationIdAndChannelAndExternalIdentity(organizationId, channel, externalIdentity);
            if (existing.isPresent()) {
                return existing.get();
            }

            UUID customerId = verified && PHONE_NATIVE_CHANNELS.contains(channel)
                    ? findLinkedCustomerByPhone(organizationId, externalIdentity).orElseGet(() -> createCustomer(organizationId))
                    : createCustomer(organizationId);

            CustomerChannelIdentity identity = new CustomerChannelIdentity();
            identity.setOrganizationId(organizationId);
            identity.setCustomerId(customerId);
            identity.setChannel(channel);
            identity.setExternalIdentity(externalIdentity);
            identity.setVerified(verified);
            identity.setReachable(true);
            return identityRepository.save(identity);
        });
    }

    /** {@code VOICE} additionally (and authoritatively) checks the existing {@code DoNotCallEntryRepository} -- see {@link CustomerChannelIdentity}'s Javadoc for why that pre-existing mechanism is never bypassed. */
    public boolean isOptedOut(UUID organizationId, ConversationChannel channel, String externalIdentity) {
        if (channel == ConversationChannel.VOICE && doNotCallEntryRepository.existsByOrganizationIdAndPhoneNumber(organizationId, externalIdentity)) {
            return true;
        }
        return identityRepository.findByOrganizationIdAndChannelAndExternalIdentity(organizationId, channel, externalIdentity)
                .map(CustomerChannelIdentity::isOptedOut)
                .orElse(false);
    }

    /** Marks the channel-agnostic opt-out flag; {@code VOICE} opt-outs should ALSO be recorded via the existing {@code RecordDoNotCallTool}/{@code DoNotCallEntryRepository} path -- this method does not duplicate that write, it only covers channels with no pre-existing mechanism (WhatsApp, Instagram). */
    public void recordOptOut(UUID organizationId, ConversationChannel channel, String externalIdentity) {
        transactionTemplate.executeWithoutResult(status -> identityRepository
                .findByOrganizationIdAndChannelAndExternalIdentity(organizationId, channel, externalIdentity)
                .ifPresent(identity -> {
                    identity.setOptedOut(true);
                    identityRepository.save(identity);
                }));
    }

    /**
     * Attaches an ADDITIONAL identity to an already-known {@link Customer} -- used when a single
     * trusted event reveals more than one reachable address at once (e.g. a lead captured over
     * Instagram states a phone number: the Instagram identity already resolved a {@link
     * Customer}, and this records that same customer is also reachable by phone, WITHOUT
     * re-running the phone-based auto-link search, since the target customer is already known
     * with certainty). {@code verified=false} for a customer-stated phone number (not
     * provider-confirmed) is the correct default -- see {@link CustomerChannelIdentity}'s Javadoc
     * on why only a phone-native channel's OWN provider-verified number is ever {@code verified}.
     * A no-op if this exact (organization, channel, identity) is already recorded.
     */
    public void attachAdditionalIdentity(UUID organizationId, UUID customerId, ConversationChannel channel, String externalIdentity, boolean verified) {
        if (externalIdentity == null || externalIdentity.isBlank()) {
            return;
        }
        transactionTemplate.executeWithoutResult(status -> {
            if (identityRepository.findByOrganizationIdAndChannelAndExternalIdentity(organizationId, channel, externalIdentity).isPresent()) {
                return;
            }
            CustomerChannelIdentity identity = new CustomerChannelIdentity();
            identity.setOrganizationId(organizationId);
            identity.setCustomerId(customerId);
            identity.setChannel(channel);
            identity.setExternalIdentity(externalIdentity);
            identity.setVerified(verified);
            identity.setReachable(true);
            identityRepository.save(identity);
        });
    }

    public Optional<CustomerChannelIdentity> findIdentity(UUID organizationId, ConversationChannel channel, String externalIdentity) {
        return identityRepository.findByOrganizationIdAndChannelAndExternalIdentity(organizationId, channel, externalIdentity);
    }

    /** Phase Q1: {@code SmartChannelSelector}'s response-history scoring input -- called by {@link com.aiagent.platform.journey.JourneyExecutionRunner} immediately after a {@code SEND_MESSAGE} step actually dispatches successfully. A no-op if the identity no longer exists. */
    public void recordMessageSent(UUID organizationId, ConversationChannel channel, String externalIdentity) {
        transactionTemplate.executeWithoutResult(status -> identityRepository
                .findByOrganizationIdAndChannelAndExternalIdentity(organizationId, channel, externalIdentity)
                .ifPresent(identity -> {
                    identity.setMessagesSent(identity.getMessagesSent() + 1);
                    identity.setLastMessageSentAt(java.time.LocalDateTime.now());
                    identityRepository.save(identity);
                }));
    }

    /** The counterpart to {@link #recordMessageSent} -- called for EVERY inbound reply on this identity's channel, whether or not a journey happens to be running for this customer right now, so response-rate history stays accurate regardless of journey activity. */
    public void recordReplyReceived(UUID organizationId, ConversationChannel channel, String externalIdentity) {
        transactionTemplate.executeWithoutResult(status -> identityRepository
                .findByOrganizationIdAndChannelAndExternalIdentity(organizationId, channel, externalIdentity)
                .ifPresent(identity -> {
                    identity.setRepliesReceived(identity.getRepliesReceived() + 1);
                    identity.setLastReplyAt(java.time.LocalDateTime.now());
                    identityRepository.save(identity);
                }));
    }

    public List<CustomerChannelIdentity> listIdentities(UUID organizationId, UUID customerId) {
        return identityRepository.findByOrganizationIdAndCustomerId(organizationId, customerId);
    }

    private Optional<UUID> findLinkedCustomerByPhone(UUID organizationId, String phone) {
        String normalized = normalizePhone(phone);
        return identityRepository
                .findByOrganizationIdAndChannelInAndExternalIdentityAndVerifiedTrue(organizationId, PHONE_NATIVE_CHANNELS, phone)
                .stream()
                .filter(identity -> normalizePhone(identity.getExternalIdentity()).equals(normalized))
                .map(CustomerChannelIdentity::getCustomerId)
                .findFirst();
    }

    private UUID createCustomer(UUID organizationId) {
        Customer customer = new Customer();
        customer.setOrganizationId(organizationId);
        return customerRepository.save(customer).getId();
    }

    private String normalizePhone(String phone) {
        return phone == null ? "" : NON_DIGIT.matcher(phone.trim()).replaceAll("");
    }
}
