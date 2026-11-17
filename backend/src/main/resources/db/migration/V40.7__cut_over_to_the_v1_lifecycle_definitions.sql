-- The cutover: existing work moves onto the seeded v1 Definition Versions, and the Lifecycle
-- Records stop storing a State name and reference the State row instead. Runs after the seed, in
-- one transaction, forward only.
--
-- * Pre-flight asserts run first and abort the whole file instead of writing a NULL: v1 exists for
--   both Definition Scopes, and every name the Lifecycle Records hold is a v1 State of its scope.
--   Nothing replays this file against old rows, so these asserts are its safety net.
-- * Every Negotiation, drafts included, is pinned to the Negotiation v1. A Negotiation already
--   pinned keeps its pin, because a pin never changes. The pin becomes NOT NULL.
-- * A Resource link is pinned to the Resource v1 only when Spawn has run for it: the link holds a
--   State and its Negotiation is IN_PROGRESS, PAUSED, CONCLUDED, ABANDONED or APPROVED. Every other
--   link stays an Unstarted Lifecycle: one with no State, and one whose State an admin's Override
--   wrote before approval (DRAFT, SUBMITTED or DECLINED). The link pin stays nullable.
-- * Each Lifecycle Record references the State of the same name in its scope's v1, independent of
--   any pin. The Legacy States APPROVED and RETURNED_FOR_RESUBMISSION are declared in v1, so
--   history that names them resolves without being rewritten.
-- * The name column of both Record tables goes, and with it the three CHECK constraints that list
--   the State names an enum once declared. Both current_state columns stay names, resolved
--   through the pin.
-- * Information Requirements are not touched.

DO
$$
    DECLARE
        unresolved TEXT;
    BEGIN
        IF NOT EXISTS (SELECT 1
                       FROM lifecycle_definition
                       WHERE family_key = 'default-negotiation'
                         AND version = 1
                         AND scope = 'NEGOTIATION') THEN
            RAISE EXCEPTION 'Cutover aborted: the Negotiation Definition Version default-negotiation v1 is missing';
        END IF;
        IF NOT EXISTS (SELECT 1
                       FROM lifecycle_definition
                       WHERE family_key = 'default-resource'
                         AND version = 1
                         AND scope = 'RESOURCE') THEN
            RAISE EXCEPTION 'Cutover aborted: the Resource Definition Version default-resource v1 is missing';
        END IF;

        SELECT string_agg(DISTINCT coalesce(r.changed_to, '<null>'), ', ')
        INTO unresolved
        FROM negotiation_lifecycle_record r
        WHERE NOT EXISTS (SELECT 1
                          FROM state s
                                   JOIN lifecycle_definition d ON d.id = s.lifecycle_definition_id
                          WHERE d.family_key = 'default-negotiation'
                            AND d.version = 1
                            AND s.name = r.changed_to);
        IF unresolved IS NOT NULL THEN
            RAISE EXCEPTION 'Cutover aborted: negotiation_lifecycle_record names States that default-negotiation v1 does not declare: %', unresolved;
        END IF;

        SELECT string_agg(DISTINCT coalesce(r.changed_to, '<null>'), ', ')
        INTO unresolved
        FROM negotiation_resource_lifecycle_record r
        WHERE NOT EXISTS (SELECT 1
                          FROM state s
                                   JOIN lifecycle_definition d ON d.id = s.lifecycle_definition_id
                          WHERE d.family_key = 'default-resource'
                            AND d.version = 1
                            AND s.name = r.changed_to);
        IF unresolved IS NOT NULL THEN
            RAISE EXCEPTION 'Cutover aborted: negotiation_resource_lifecycle_record names States that default-resource v1 does not declare: %', unresolved;
        END IF;
    END
$$;

-- Negotiation pins

UPDATE negotiation
SET lifecycle_definition_id = (SELECT id
                               FROM lifecycle_definition
                               WHERE family_key = 'default-negotiation'
                                 AND version = 1)
WHERE lifecycle_definition_id IS NULL;

ALTER TABLE negotiation
    ALTER COLUMN lifecycle_definition_id SET NOT NULL;

CREATE INDEX negotiation_lifecycle_definition_id_idx ON negotiation (lifecycle_definition_id);

-- Resource link pins

UPDATE negotiation_resource_link l
SET lifecycle_definition_id = (SELECT id
                               FROM lifecycle_definition
                               WHERE family_key = 'default-resource'
                                 AND version = 1)
FROM negotiation n
WHERE n.id = l.negotiation_id
  AND l.lifecycle_definition_id IS NULL
  AND l.current_state IS NOT NULL
  AND n.current_state IN ('IN_PROGRESS', 'PAUSED', 'CONCLUDED', 'ABANDONED', 'APPROVED');

CREATE INDEX negotiation_resource_link_lifecycle_definition_id_idx
    ON negotiation_resource_link (lifecycle_definition_id);

-- Lifecycle Records reference their State

ALTER TABLE negotiation_lifecycle_record
    ADD COLUMN state_id BIGINT,
    ADD CONSTRAINT fk_negotiation_lifecycle_record_state FOREIGN KEY (state_id)
        REFERENCES state (id) ON DELETE RESTRICT;

UPDATE negotiation_lifecycle_record r
SET state_id = s.id
FROM state s
         JOIN lifecycle_definition d ON d.id = s.lifecycle_definition_id
WHERE d.family_key = 'default-negotiation'
  AND d.version = 1
  AND s.name = r.changed_to;

ALTER TABLE negotiation_lifecycle_record
    ALTER COLUMN state_id SET NOT NULL;

ALTER TABLE negotiation_resource_lifecycle_record
    ADD COLUMN state_id BIGINT,
    ADD CONSTRAINT fk_negotiation_resource_lifecycle_record_state FOREIGN KEY (state_id)
        REFERENCES state (id) ON DELETE RESTRICT;

UPDATE negotiation_resource_lifecycle_record r
SET state_id = s.id
FROM state s
         JOIN lifecycle_definition d ON d.id = s.lifecycle_definition_id
WHERE d.family_key = 'default-resource'
  AND d.version = 1
  AND s.name = r.changed_to;

ALTER TABLE negotiation_resource_lifecycle_record
    ALTER COLUMN state_id SET NOT NULL;

-- Drops

ALTER TABLE negotiation
    DROP CONSTRAINT negotiation_current_state_check;

ALTER TABLE negotiation_lifecycle_record
    DROP CONSTRAINT negotiation_lifecycle_record_changed_to_check,
    DROP COLUMN changed_to;

ALTER TABLE negotiation_resource_lifecycle_record
    DROP CONSTRAINT negotiation_resource_changed_to_check,
    DROP COLUMN changed_to;
