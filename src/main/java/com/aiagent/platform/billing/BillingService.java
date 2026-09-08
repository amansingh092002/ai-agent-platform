package com.aiagent.platform.billing;

import com.aiagent.platform.auth.User;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.billing.dto.BillingResponse;
import com.aiagent.platform.billing.dto.BillingUsageResponse;
import com.aiagent.platform.billing.dto.CheckoutResponse;
import com.aiagent.platform.billing.dto.PortalResponse;
import com.aiagent.platform.billing.stripe.StripeGateway;
import com.aiagent.platform.llm.LlmUsageRecordRepository;
import com.aiagent.platform.llm.OrganizationLlmQuota;
import com.aiagent.platform.llm.OrganizationLlmQuotaRepository;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import jakarta.persistence.EntityNotFoundException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the organization-facing side of billing: reading current plan/usage, starting a Stripe
 * Checkout session, opening the Stripe customer portal, and cancel-at-period-end. Applying a
 * plan's limits to the existing quota system ({@link #applyPlanLimits}) is also called from
 * {@code StripeWebhookService} once a webhook event is verified -- this class never trusts a
 * plan/subscription value from a raw client request (see {@code BillingController}'s Javadoc).
 *
 * <p><strong>Quota provisioning is lazy, not automatic at organization creation.</strong> A
 * fresh {@link OrganizationBilling} row (plan {@link BillingPlan#FREE}, status {@link
 * SubscriptionStatus#NONE}) -- and, with it, the organization's FREE-plan {@code
 * OrganizationLlmQuota} row -- is provisioned the first time this organization's billing state is
 * actually read (see {@link #getOrCreateBilling}), not from {@code OrganizationService
 * #createOrganization}. This is a deliberate choice: a large number of this codebase's existing
 * tests construct a bare {@code OrganizationLlmQuota} row directly against a freshly created
 * organization to exercise {@code LlmUsageGuard}'s quota-check paths; auto-inserting one at
 * organization-creation time would collide with every one of those on the table's {@code
 * UNIQUE(organization_id)} constraint. Provisioning on first billing access is fully backward
 * compatible with all of that existing test fixture code (which never touches the new billing
 * endpoints), while still meeting the phase's own goal in the real product flow: a business owner
 * who opens their new organization's Billing page immediately gets a working FREE-tier quota.
 */
@Service
public class BillingService {

    private static final Logger log = LoggerFactory.getLogger(BillingService.class);
    private static final String PERMISSION_ORGANIZATION_MANAGE = "ORGANIZATION_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final OrganizationBillingRepository billingRepository;
    private final OrganizationLlmQuotaRepository quotaRepository;
    private final LlmUsageRecordRepository usageRecordRepository;
    private final UserRepository userRepository;
    private final BillingPlansProperties plansProperties;
    private final StripeGateway stripeGateway;
    private final String priceStarter;
    private final String pricePro;
    private final String priceBusiness;
    private final String successUrl;
    private final String cancelUrl;

    public BillingService(
            OrganizationMembershipService organizationMembershipService,
            OrganizationBillingRepository billingRepository,
            OrganizationLlmQuotaRepository quotaRepository,
            LlmUsageRecordRepository usageRecordRepository,
            UserRepository userRepository,
            BillingPlansProperties plansProperties,
            StripeGateway stripeGateway,
            @Value("${STRIPE_PRICE_STARTER:}") String priceStarter,
            @Value("${STRIPE_PRICE_PRO:}") String pricePro,
            @Value("${STRIPE_PRICE_BUSINESS:}") String priceBusiness,
            @Value("${STRIPE_SUCCESS_URL:}") String successUrl,
            @Value("${STRIPE_CANCEL_URL:}") String cancelUrl) {
        this.organizationMembershipService = organizationMembershipService;
        this.billingRepository = billingRepository;
        this.quotaRepository = quotaRepository;
        this.usageRecordRepository = usageRecordRepository;
        this.userRepository = userRepository;
        this.plansProperties = plansProperties;
        this.stripeGateway = stripeGateway;
        this.priceStarter = priceStarter;
        this.pricePro = pricePro;
        this.priceBusiness = priceBusiness;
        this.successUrl = successUrl;
        this.cancelUrl = cancelUrl;
    }

    /** The full plan comparison table (see {@code PlanCatalogEntryResponse}) -- static, backend-configured data, not organization-specific, but still requires active membership like every other read here so an unauthenticated caller can't probe it. */
    @Transactional(readOnly = true)
    public java.util.List<com.aiagent.platform.billing.dto.PlanCatalogEntryResponse> getPlanCatalog(UUID organizationId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        return java.util.Arrays.stream(BillingPlan.values())
                .map(plan -> {
                    PlanLimits limits = plansProperties.require(plan);
                    return new com.aiagent.platform.billing.dto.PlanCatalogEntryResponse(
                            plan,
                            limits.monthlyRequestLimit(),
                            limits.monthlyInputTokenLimit(),
                            limits.monthlyOutputTokenLimit(),
                            limits.maxAgents(),
                            limits.maxKnowledgeBases(),
                            limits.maxDocuments(),
                            limits.maxTeamMembers(),
                            limits.calendarEnabled(),
                            limits.crmEnabled(),
                            limits.emailEnabled(),
                            limits.memoryEnabled(),
                            limits.widgetEnabled());
                })
                .toList();
    }

    /**
     * Deliberately NOT {@code readOnly = true}: {@link #getOrCreateBilling} can write (lazily
     * provisioning a fresh FREE-plan billing/quota row -- see its Javadoc) and, due to Spring
     * AOP self-invocation, that call joins THIS method's own transaction rather than starting a
     * genuinely separate one. A {@code readOnly} transaction sets the JDBC connection itself
     * read-only, and PostgreSQL then rejects any INSERT inside it with "cannot execute INSERT in
     * a read-only transaction" -- this only ever manifests when this method is the actual
     * outermost transaction boundary (a real request), never inside this codebase's
     * {@code @Transactional}-per-test-class suite, where the surrounding test transaction (not
     * read-only) is what actually gets joined instead, silently masking the bug. Found via manual
     * verification against a real running instance, not the automated suite.
     */
    @Transactional
    public BillingResponse getBilling(UUID organizationId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        OrganizationBilling billing = getOrCreateBilling(organizationId);
        return toBillingResponse(billing);
    }

    /** Not {@code readOnly = true} -- see {@link #getBilling}'s Javadoc; this method calls the same lazily-provisioning {@link #getOrCreateBilling}. */
    @Transactional
    public BillingUsageResponse getUsage(UUID organizationId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        OrganizationBilling billing = getOrCreateBilling(organizationId);
        PlanLimits limits = plansProperties.require(billing.getPlan());
        OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId).orElse(null);

        Instant periodStart = resolveUsagePeriodStart(billing);
        java.time.LocalDateTime since = java.time.LocalDateTime.ofInstant(periodStart, ZoneOffset.UTC);
        long usedRequests = usageRecordRepository.countByOrganizationIdAndCreatedAtGreaterThanEqual(organizationId, since);
        long usedInputTokens = usageRecordRepository.sumInputTokensByOrganizationIdSince(organizationId, since);
        long usedOutputTokens = usageRecordRepository.sumOutputTokensByOrganizationIdSince(organizationId, since);

        long requestLimit = quota != null ? quota.getMonthlyRequestLimit() : limits.monthlyRequestLimit();
        return new BillingUsageResponse(
                periodStart,
                requestLimit,
                usedRequests,
                Math.max(0, requestLimit - usedRequests),
                limits.monthlyInputTokenLimit(),
                usedInputTokens,
                Math.max(0, limits.monthlyInputTokenLimit() - usedInputTokens),
                limits.monthlyOutputTokenLimit(),
                usedOutputTokens,
                Math.max(0, limits.monthlyOutputTokenLimit() - usedOutputTokens));
    }

    @Transactional
    public CheckoutResponse createCheckoutSession(UUID organizationId, Long userId, BillingPlan requestedPlan) {
        OrganizationMember membership = requireManage(organizationId, userId);
        String priceId = resolvePriceId(requestedPlan);

        OrganizationBilling billing = getOrCreateBilling(organizationId);
        if (billing.getStripeCustomerId() == null) {
            User user = userRepository.findByNumericId(userId).orElseThrow(() -> new EntityNotFoundException("User not found"));
            String customerId = stripeGateway.createCustomer(user.getEmail(), organizationId.toString());
            billing.setStripeCustomerId(customerId);
            billingRepository.save(billing);
        }

        StripeGateway.CheckoutSessionResult session = stripeGateway.createCheckoutSession(
                billing.getStripeCustomerId(), priceId, organizationId.toString(), successUrl, cancelUrl);
        return new CheckoutResponse(session.checkoutUrl());
    }

    @Transactional(readOnly = true)
    public PortalResponse createPortalSession(UUID organizationId, Long userId) {
        requireManage(organizationId, userId);
        OrganizationBilling billing = billingRepository.findByOrganizationId(organizationId).orElseThrow(BillingCustomerNotFoundException::new);
        if (billing.getStripeCustomerId() == null) {
            throw new BillingCustomerNotFoundException();
        }
        String url = stripeGateway.createPortalSession(billing.getStripeCustomerId(), cancelUrl);
        return new PortalResponse(url);
    }

    @Transactional
    public BillingResponse cancelAtPeriodEnd(UUID organizationId, Long userId) {
        requireManage(organizationId, userId);
        OrganizationBilling billing = billingRepository.findByOrganizationId(organizationId).orElseThrow(BillingCustomerNotFoundException::new);
        if (billing.getStripeSubscriptionId() == null) {
            throw new BillingCustomerNotFoundException();
        }
        stripeGateway.setCancelAtPeriodEnd(billing.getStripeSubscriptionId(), true);
        // Optimistic local reflection of a call we ourselves just made successfully to Stripe --
        // not "trusting the frontend" (see the class Javadoc): the authoritative confirmation
        // still arrives (and idempotently re-applies the same value) via the subsequent
        // customer.subscription.updated webhook.
        billing.setCancelAtPeriodEnd(true);
        return toBillingResponse(billingRepository.save(billing));
    }

    /**
     * Called only by {@code StripeWebhookService} after signature verification -- never from a
     * raw client request. Applies the full subscription state from a verified Stripe event, then
     * immediately re-applies the resulting plan's limits to the existing quota system ({@link
     * #applyPlanLimits}) so enforcement reflects the new plan on the very next LLM request.
     */
    @Transactional
    public void applySubscriptionState(
            String stripeCustomerId,
            String stripeSubscriptionId,
            String stripePriceId,
            BillingPlan plan,
            SubscriptionStatus status,
            Instant currentPeriodStart,
            Instant currentPeriodEnd,
            boolean cancelAtPeriodEnd,
            Instant trialEnd) {
        OrganizationBilling billing = billingRepository.findByStripeCustomerId(stripeCustomerId).orElse(null);
        if (billing == null) {
            // A subscription event for a Stripe customer this application never created/recorded
            // -- nothing safe to do with it (see the class Javadoc: tenant resolution is always
            // by our own previously-recorded stripeCustomerId, never trusted from the event
            // payload's metadata alone). Logged by the caller; silently ignored here.
            return;
        }
        billing.setStripeSubscriptionId(stripeSubscriptionId);
        billing.setStripePriceId(stripePriceId);
        billing.setPlan(plan);
        billing.setSubscriptionStatus(status);
        billing.setCurrentPeriodStart(currentPeriodStart);
        billing.setCurrentPeriodEnd(currentPeriodEnd);
        billing.setCancelAtPeriodEnd(cancelAtPeriodEnd);
        billing.setTrialEnd(trialEnd);
        billingRepository.save(billing);

        applyPlanLimits(billing.getOrganizationId(), plan);
    }

    /** Reads back an organization's current plan without any side effect -- used by {@code StripeWebhookService} as a safe fallback when a subscription event's price id doesn't match any configured plan price, so an unrecognized price never silently changes the organization's plan. */
    @Transactional(readOnly = true)
    public BillingPlan currentPlan(String stripeCustomerId) {
        return billingRepository.findByStripeCustomerId(stripeCustomerId).map(OrganizationBilling::getPlan).orElse(BillingPlan.FREE);
    }

    /** Maps a Stripe Price ID back to the internal {@link BillingPlan} it was configured for -- the inverse of {@link #resolvePriceId}. Empty when the price doesn't match any of the three configured paid-plan prices (e.g. a price created directly in the Stripe dashboard outside this application's configuration). */
    public java.util.Optional<BillingPlan> resolvePlanForPriceId(String priceId) {
        if (priceId == null) {
            return java.util.Optional.empty();
        }
        if (priceId.equals(priceStarter) && !priceStarter.isBlank()) {
            return java.util.Optional.of(BillingPlan.STARTER);
        }
        if (priceId.equals(pricePro) && !pricePro.isBlank()) {
            return java.util.Optional.of(BillingPlan.PRO);
        }
        if (priceId.equals(priceBusiness) && !priceBusiness.isBlank()) {
            return java.util.Optional.of(BillingPlan.BUSINESS);
        }
        return java.util.Optional.empty();
    }

    /** Best-effort, faster-than-waiting-for-subscription.updated reaction to a failed payment -- see the phase's own spending-protection goal. Never the sole source of truth; the authoritative status still arrives via {@link #applySubscriptionState}. */
    @Transactional
    public void markPastDue(String stripeCustomerId) {
        billingRepository.findByStripeCustomerId(stripeCustomerId).ifPresent(billing -> {
            if (billing.getSubscriptionStatus() == SubscriptionStatus.ACTIVE || billing.getSubscriptionStatus() == SubscriptionStatus.TRIALING) {
                billing.setSubscriptionStatus(SubscriptionStatus.PAST_DUE);
                billingRepository.save(billing);
            }
        });
    }

    /**
     * Reverts an organization to the FREE plan (subscription ended/deleted) -- never deletes any
     * customer data (agents, knowledge bases, memories, ...): existing resources beyond the FREE
     * plan's limits simply remain, and {@code PlanLimitService} blocks further creation until the
     * organization upgrades again. See the phase's own explicit "do not destroy customer data on
     * downgrade" requirement.
     */
    @Transactional
    public void revertToFree(String stripeCustomerId) {
        OrganizationBilling billing = billingRepository.findByStripeCustomerId(stripeCustomerId).orElse(null);
        if (billing == null) {
            return;
        }
        billing.setPlan(BillingPlan.FREE);
        billing.setSubscriptionStatus(SubscriptionStatus.CANCELED);
        billing.setCancelAtPeriodEnd(false);
        billingRepository.save(billing);

        applyPlanLimits(billing.getOrganizationId(), BillingPlan.FREE);
    }

    /**
     * Writes a plan's request/token limits into the organization's EXISTING {@link
     * OrganizationLlmQuota} row (find-or-create, never a second quota table/mechanism) -- {@code
     * LlmUsageGuard}'s own enforcement logic is completely unmodified by this phase and continues
     * to read this exact same row. See {@link PlanLimits}'s Javadoc for why the plan's separate
     * input/output token limits collapse into this column's single combined total. {@code
     * dailyRequestLimit} is deliberately left untouched -- the plan model has no daily dimension;
     * an organization admin may still optionally layer one on top via the pre-existing {@code
     * PATCH .../quota} endpoint, which remains fully available and unrelated to this method.
     *
     * <p>Implemented as a real Postgres {@code INSERT ... ON CONFLICT ... DO UPDATE} ({@link
     * OrganizationLlmQuotaRepository#upsertPlanLimits}) rather than an application-level
     * find-then-insert-or-update -- see that method's Javadoc for why: PostgreSQL aborts an
     * entire transaction the instant any statement inside it fails, so a caught constraint
     * violation followed by an in-transaction retry cannot work for two organizations racing to
     * provision the same quota row for the first time. The atomic upsert has no such failure
     * mode at all.
     */
    @Transactional
    public void applyPlanLimits(UUID organizationId, BillingPlan plan) {
        PlanLimits limits = plansProperties.require(plan);
        quotaRepository.upsertPlanLimits(organizationId, limits.monthlyTokenLimit(), limits.monthlyRequestLimit());
    }

    /**
     * Find-or-create, never a second insert for an organization that already has a row -- see the
     * class Javadoc for why this is deliberately NOT called from organization creation. Uses
     * {@link OrganizationBillingRepository#insertDefaultIfAbsent}, the same atomic-upsert
     * approach as {@link #applyPlanLimits}, so two concurrent first callers (e.g. two browser tabs
     * both loading the Billing page for the first time) can never conflict.
     */
    @Transactional
    public OrganizationBilling getOrCreateBilling(UUID organizationId) {
        return billingRepository.findByOrganizationId(organizationId).orElseGet(() -> {
            billingRepository.insertDefaultIfAbsent(organizationId);
            applyPlanLimits(organizationId, BillingPlan.FREE);
            return billingRepository.findByOrganizationId(organizationId)
                    .orElseThrow(() -> new IllegalStateException("Billing record was just inserted but could not be re-read"));
        });
    }

    /**
     * Stripe's own current billing period, when a real subscription is active -- otherwise (FREE
     * plan, no subscription ever started) an application-defined monthly UTC period, matching
     * {@code LlmUsageGuard#validateQuota}'s own existing "start of the current UTC calendar
     * month" convention exactly, so usage figures shown here always agree with what {@code
     * LlmUsageGuard} itself is enforcing.
     */
    private Instant resolveUsagePeriodStart(OrganizationBilling billing) {
        if (billing.getCurrentPeriodStart() != null
                && (billing.getSubscriptionStatus() == SubscriptionStatus.ACTIVE
                        || billing.getSubscriptionStatus() == SubscriptionStatus.TRIALING
                        || billing.getSubscriptionStatus() == SubscriptionStatus.PAST_DUE)) {
            return billing.getCurrentPeriodStart();
        }
        return LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private String resolvePriceId(BillingPlan plan) {
        String priceId = switch (plan) {
            case STARTER -> priceStarter;
            case PRO -> pricePro;
            case BUSINESS -> priceBusiness;
            case FREE -> throw new InvalidBillingPlanException("FREE has no Stripe checkout -- it is the default, no-subscription state");
        };
        if (priceId == null || priceId.isBlank()) {
            throw new BillingNotConfiguredException();
        }
        return priceId;
    }

    private OrganizationMember requireManage(UUID organizationId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());
        return membership;
    }

    private BillingResponse toBillingResponse(OrganizationBilling billing) {
        PlanLimits limits = plansProperties.require(billing.getPlan());
        return new BillingResponse(
                billing.getPlan(),
                billing.getSubscriptionStatus(),
                billing.getCurrentPeriodStart(),
                billing.getCurrentPeriodEnd(),
                billing.isCancelAtPeriodEnd(),
                billing.getTrialEnd(),
                limits.maxAgents(),
                limits.maxKnowledgeBases(),
                limits.maxDocuments(),
                limits.maxTeamMembers(),
                limits.calendarEnabled(),
                limits.crmEnabled(),
                limits.emailEnabled(),
                limits.memoryEnabled(),
                limits.widgetEnabled(),
                limits.whatsappEnabled(),
                limits.instagramEnabled(),
                limits.voiceEnabled(),
                limits.journeyAutomationEnabled());
    }
}
