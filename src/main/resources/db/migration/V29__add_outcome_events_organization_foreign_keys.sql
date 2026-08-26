-- V28 created outcome_events/organization_outcome_value_config without a foreign key back to
-- organizations, unlike every other per-organization table in this codebase (organization_billing,
-- organization_guardrail_policies, leads, appointments, agents, conversations -- all ON DELETE
-- CASCADE). V28 was already applied, so it cannot be edited (its checksum is locked in Flyway's
-- history) -- this purely additive follow-up closes the gap instead. Both tables were verified
-- empty of orphaned rows before this ran.

ALTER TABLE outcome_events
    ADD CONSTRAINT fk_outcome_events_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE;

ALTER TABLE organization_outcome_value_config
    ADD CONSTRAINT fk_organization_outcome_value_config_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE;
