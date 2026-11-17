-- Version 1 of the two Definition Families every installation starts with: one for Negotiations
-- and one for Resources, both active, the Resource family the Global Default. New Negotiations pin
-- the Negotiation version when they are created, and Spawn pins the Resource version.
--
-- The rows describe the Lifecycle as Spring Statemachine and the Lifecycle enums ran it before
-- Definition Versions existed. They were transcribed by hand, because that graph alone lacks
-- labels, descriptions and who may fire what:
--
-- * States, Events and Transitions follow that graph. The initial State of both versions is
--   SUBMITTED, as in that configuration; a Negotiation created as a draft is put in DRAFT by its
--   creation, outside the Lifecycle.
-- * Labels and descriptions are the ones the API showed from the enums. progress_order is each
--   State's position in its enum's list of States, so the ordinal the API returns for a Resource
--   State keeps its value.
-- * Required Authority is a set. A Negotiation Transition is open to an admin or the creator,
--   except APPROVE and DECLINE, which only an admin may fire. A Resource Transition names exactly
--   one of admin, representative or creator, as before.
-- * AUTO_CONCLUDE is the one System Event: IN_PROGRESS to CONCLUDED, fired only by the system and
--   only once every Resource is finished. A person still concludes with CONCLUDE, unguarded. It
--   runs no Action, like CONCLUDE.
-- * Only RESOURCE_MADE_AVAILABLE and RESOURCE_UNAVAILABLE are terminal, because those are the two
--   States that let a Negotiation conclude by itself under Spring Statemachine. A Negotiation
--   whose Resources end in RESOURCE_NOT_MADE_AVAILABLE or RESOURCE_UNAVAILABLE_WILLING_TO_COLLECT
--   keeps running. No Negotiation State is terminal, because nothing asks.
-- * APPROVED and RETURNED_FOR_RESUBMISSION are Legacy States: declared, so the history that names
--   them still resolves, with no Transition in or out. Mapping them onto another State would
--   rewrite that history.
-- * START and RETURN_FOR_RESUBMISSION are left out. Neither had a Transition.
-- * OVERRIDE is a Resource Event with no Transition. It is the name a direct State change by an
--   admin appears under.
-- * Every Resource Transition requires the parent Negotiation to be IN_PROGRESS, through one
--   definition-wide Guard whose params name it, as the Resource service required in code.
-- * Post visibility moves on the same three Transitions as before. Approval and resumption also
--   start the Resource Lifecycles.
--
-- Every id is looked up by family_key and name, never written as a literal, so the file does not
-- depend on the sequences.

INSERT INTO lifecycle_definition (scope, family_key, name, version, active, is_global_default)
VALUES ('NEGOTIATION', 'default-negotiation', 'Negotiation lifecycle', 1, TRUE, FALSE),
       ('RESOURCE', 'default-resource', 'Resource lifecycle', 1, TRUE, TRUE);

-- States

INSERT INTO state (lifecycle_definition_id, name, label, description, initial, terminal,
                   progress_order)
SELECT d.id, s.name, s.label, s.description, s.initial, FALSE, s.progress_order
FROM (VALUES ('DRAFT', 'Draft',
              'The negotiation request has been drafted. The requester has to complete the request before submitting it for review',
              FALSE, 0),
             ('SUBMITTED', 'Under review', 'The negotiation has been submitted for review', TRUE, 1),
             ('APPROVED', 'Approved', 'The negotiation has been approved', FALSE, 2),
             ('DECLINED', 'Declined', 'The negotiation has been declined', FALSE, 3),
             ('IN_PROGRESS', 'In Progress', 'The negotiation is currently in progress', FALSE, 4),
             ('PAUSED', 'Paused', 'The negotiation is paused', FALSE, 5),
             ('CONCLUDED', 'Concluded', 'The negotiation has been concluded', FALSE, 6),
             ('ABANDONED', 'Abandoned', 'The negotiation has been abandoned', FALSE, 7))
         AS s (name, label, description, initial, progress_order)
         JOIN lifecycle_definition d ON d.family_key = 'default-negotiation' AND d.version = 1;

INSERT INTO state (lifecycle_definition_id, name, label, description, initial, terminal,
                   progress_order)
SELECT d.id, s.name, s.label, s.description, s.initial, s.terminal, s.progress_order
FROM (VALUES ('SUBMITTED', 'Submitted', 'Initial state', TRUE, FALSE, 0),
             ('REPRESENTATIVE_UNREACHABLE', 'Representative Unreachable',
              'This resource does not have any representatives in the system', FALSE, FALSE, 1),
             ('REPRESENTATIVE_CONTACTED', 'Representative Contacted',
              'Representative of the given resource was notified about this new request', FALSE,
              FALSE, 2),
             ('RETURNED_FOR_RESUBMISSION', 'Returned for Resubmission',
              'A representative has asked for further clarification of the request', FALSE, FALSE,
              3),
             ('CHECKING_AVAILABILITY', 'Checking Availability',
              'Currently checking availability of the resource', FALSE, FALSE, 4),
             ('RESOURCE_UNAVAILABLE_WILLING_TO_COLLECT', 'Resource Unavailable, Willing to Collect',
              'The resource is unavailable at this time, but the organization is willing to collect it and make it available for access',
              FALSE, FALSE, 5),
             ('RESOURCE_UNAVAILABLE', 'Resource Unavailable',
              'The resource is unavailable for access', FALSE, TRUE, 6),
             ('RESOURCE_AVAILABLE', 'Resource Available', 'The resource is available for access',
              FALSE, FALSE, 7),
             ('ACCESS_CONDITIONS_INDICATED', 'Access Conditions Indicated',
              'A representative has indicated access conditions for the resource', FALSE, FALSE, 8),
             ('ACCESS_CONDITIONS_MET', 'Access Conditions Met',
              'Access conditions for the resource have been met by the requester', FALSE, FALSE, 9),
             ('RESOURCE_NOT_MADE_AVAILABLE', 'Resource Not Made Available',
              'The resource has not been made available', FALSE, FALSE, 10),
             ('RESOURCE_MADE_AVAILABLE', 'Resource Made Available',
              'The resource has been made available', FALSE, TRUE, 11))
         AS s (name, label, description, initial, terminal, progress_order)
         JOIN lifecycle_definition d ON d.family_key = 'default-resource' AND d.version = 1;

-- Events

INSERT INTO event (lifecycle_definition_id, name, label, description)
SELECT d.id, e.name, e.label, e.description
FROM (VALUES ('SUBMIT', 'Submit', 'Submit the negotiation'),
             ('APPROVE', 'Approve', 'Approve the negotiation'),
             ('DECLINE', 'Decline', 'Decline the negotiation'),
             ('PAUSE', 'Pause', 'Pause the negotiation'),
             ('UNPAUSE', 'Unpause', 'Unpause the negotiation'),
             ('ABANDON', 'Abandon', 'Abandon the negotiation'),
             ('CONCLUDE', 'Conclude', 'Conclude the negotiation'),
             ('AUTO_CONCLUDE', 'Conclude automatically',
              'Conclude the negotiation once every resource has finished'))
         AS e (name, label, description)
         JOIN lifecycle_definition d ON d.family_key = 'default-negotiation' AND d.version = 1;

INSERT INTO event (lifecycle_definition_id, name, label, description)
SELECT d.id, e.name, e.label, e.description
FROM (VALUES ('CONTACT', 'Contact', 'Contact representatives'),
             ('MARK_AS_UNREACHABLE', 'Mark as Unreachable', 'Mark representatives as unreachable'),
             ('MARK_AS_CHECKING_AVAILABILITY', 'Mark as Checking Availability',
              'Mark as checking availability'),
             ('MARK_AS_AVAILABLE', 'Mark as Available', 'Mark the resource as available for access'),
             ('MARK_AS_UNAVAILABLE', 'Mark as Unavailable',
              'Mark the resource as unavailable for access'),
             ('MARK_AS_CURRENTLY_UNAVAILABLE_BUT_WILLING_TO_COLLECT',
              'Mark as Currently Unavailable, But Willing to Collect',
              'Mark the resource as currently unavailable, but willing to collect'),
             ('STEP_AWAY', 'Step Away', 'Step away. Not interested in collaboration'),
             ('INDICATE_ACCESS_CONDITIONS', 'Indicate Access Conditions',
              'Indicate access conditions for the resource'),
             ('ACCEPT_ACCESS_CONDITIONS', 'Accept Access Conditions',
              'Accept access conditions for the resource'),
             ('DECLINE_ACCESS_CONDITIONS', 'Decline Access Conditions',
              'Decline access conditions for the resource'),
             ('GRANT_ACCESS_TO_RESOURCE', 'Grant Access to Resource', 'Grant access to the resource'),
             ('OVERRIDE', 'Override current state',
              'Override current state, ignoring state machine guards'))
         AS e (name, label, description)
         JOIN lifecycle_definition d ON d.family_key = 'default-resource' AND d.version = 1;

-- Transitions

INSERT INTO transition (lifecycle_definition_id, from_state_id, event_id, to_state_id,
                        required_authority)
SELECT d.id, f.id, e.id, t.id, x.required_authority::VARCHAR[]
FROM (VALUES ('DRAFT', 'SUBMIT', 'SUBMITTED', '{IS_ADMIN,IS_CREATOR}'),
             ('SUBMITTED', 'APPROVE', 'IN_PROGRESS', '{IS_ADMIN}'),
             ('SUBMITTED', 'DECLINE', 'DECLINED', '{IS_ADMIN}'),
             ('IN_PROGRESS', 'PAUSE', 'PAUSED', '{IS_ADMIN,IS_CREATOR}'),
             ('IN_PROGRESS', 'ABANDON', 'ABANDONED', '{IS_ADMIN,IS_CREATOR}'),
             ('IN_PROGRESS', 'CONCLUDE', 'CONCLUDED', '{IS_ADMIN,IS_CREATOR}'),
             ('IN_PROGRESS', 'AUTO_CONCLUDE', 'CONCLUDED', '{SYSTEM}'),
             ('PAUSED', 'UNPAUSE', 'IN_PROGRESS', '{IS_ADMIN,IS_CREATOR}'),
             ('PAUSED', 'ABANDON', 'ABANDONED', '{IS_ADMIN,IS_CREATOR}'))
         AS x (from_state, event, to_state, required_authority)
         JOIN lifecycle_definition d ON d.family_key = 'default-negotiation' AND d.version = 1
         JOIN state f ON f.lifecycle_definition_id = d.id AND f.name = x.from_state
         JOIN event e ON e.lifecycle_definition_id = d.id AND e.name = x.event
         JOIN state t ON t.lifecycle_definition_id = d.id AND t.name = x.to_state;

INSERT INTO transition (lifecycle_definition_id, from_state_id, event_id, to_state_id,
                        required_authority)
SELECT d.id, f.id, e.id, t.id, x.required_authority::VARCHAR[]
FROM (VALUES ('SUBMITTED', 'CONTACT', 'REPRESENTATIVE_CONTACTED', '{IS_ADMIN}'),
             ('SUBMITTED', 'MARK_AS_UNREACHABLE', 'REPRESENTATIVE_UNREACHABLE', '{IS_ADMIN}'),
             ('REPRESENTATIVE_UNREACHABLE', 'CONTACT', 'REPRESENTATIVE_CONTACTED', '{IS_ADMIN}'),
             ('REPRESENTATIVE_CONTACTED', 'MARK_AS_CHECKING_AVAILABILITY', 'CHECKING_AVAILABILITY',
              '{IS_REPRESENTATIVE}'),
             ('REPRESENTATIVE_CONTACTED', 'STEP_AWAY', 'RESOURCE_UNAVAILABLE',
              '{IS_REPRESENTATIVE}'),
             ('CHECKING_AVAILABILITY', 'MARK_AS_AVAILABLE', 'RESOURCE_AVAILABLE',
              '{IS_REPRESENTATIVE}'),
             ('CHECKING_AVAILABILITY', 'MARK_AS_UNAVAILABLE', 'RESOURCE_UNAVAILABLE',
              '{IS_REPRESENTATIVE}'),
             ('CHECKING_AVAILABILITY', 'MARK_AS_CURRENTLY_UNAVAILABLE_BUT_WILLING_TO_COLLECT',
              'RESOURCE_UNAVAILABLE_WILLING_TO_COLLECT', '{IS_REPRESENTATIVE}'),
             ('RESOURCE_AVAILABLE', 'INDICATE_ACCESS_CONDITIONS', 'ACCESS_CONDITIONS_INDICATED',
              '{IS_REPRESENTATIVE}'),
             ('RESOURCE_UNAVAILABLE_WILLING_TO_COLLECT', 'INDICATE_ACCESS_CONDITIONS',
              'ACCESS_CONDITIONS_INDICATED', '{IS_REPRESENTATIVE}'),
             ('ACCESS_CONDITIONS_INDICATED', 'ACCEPT_ACCESS_CONDITIONS', 'ACCESS_CONDITIONS_MET',
              '{IS_CREATOR}'),
             ('ACCESS_CONDITIONS_INDICATED', 'DECLINE_ACCESS_CONDITIONS',
              'RESOURCE_NOT_MADE_AVAILABLE', '{IS_CREATOR}'),
             ('ACCESS_CONDITIONS_MET', 'GRANT_ACCESS_TO_RESOURCE', 'RESOURCE_MADE_AVAILABLE',
              '{IS_REPRESENTATIVE}'))
         AS x (from_state, event, to_state, required_authority)
         JOIN lifecycle_definition d ON d.family_key = 'default-resource' AND d.version = 1
         JOIN state f ON f.lifecycle_definition_id = d.id AND f.name = x.from_state
         JOIN event e ON e.lifecycle_definition_id = d.id AND e.name = x.event
         JOIN state t ON t.lifecycle_definition_id = d.id AND t.name = x.to_state;

-- Guards

INSERT INTO guard_wiring (lifecycle_definition_id, transition_id, type_key, params, sort_order)
SELECT d.id, NULL, 'NEGOTIATION_APPROVED', '{"parentStates": ["IN_PROGRESS"]}'::jsonb, 1
FROM lifecycle_definition d
WHERE d.family_key = 'default-resource'
  AND d.version = 1;

INSERT INTO guard_wiring (lifecycle_definition_id, transition_id, type_key, params, sort_order)
SELECT d.id, tr.id, 'TERMINAL_AGGREGATION', NULL, 1
FROM lifecycle_definition d
         JOIN event e ON e.lifecycle_definition_id = d.id AND e.name = 'AUTO_CONCLUDE'
         JOIN transition tr ON tr.lifecycle_definition_id = d.id AND tr.event_id = e.id
WHERE d.family_key = 'default-negotiation'
  AND d.version = 1;

-- Actions

INSERT INTO action_wiring (transition_id, type_key, params, sort_order)
SELECT tr.id, x.type_key, x.params::JSONB, x.sort_order
FROM (VALUES ('DRAFT', 'SUBMIT', 'SET_POST_VISIBILITY', '{"scope":"PUBLIC","enabled":true}', 1),
             ('SUBMITTED', 'APPROVE', 'SET_POST_VISIBILITY', '{"scope":"PRIVATE","enabled":true}',
              1),
             ('SUBMITTED', 'APPROVE', 'SPAWN_RESOURCE_LIFECYCLES', NULL, 2),
             ('IN_PROGRESS', 'ABANDON', 'SET_POST_VISIBILITY', '{"scope":"BOTH","enabled":false}',
              1),
             ('PAUSED', 'UNPAUSE', 'SPAWN_RESOURCE_LIFECYCLES', NULL, 1))
         AS x (from_state, event, type_key, params, sort_order)
         JOIN lifecycle_definition d ON d.family_key = 'default-negotiation' AND d.version = 1
         JOIN state f ON f.lifecycle_definition_id = d.id AND f.name = x.from_state
         JOIN event e ON e.lifecycle_definition_id = d.id AND e.name = x.event
         JOIN transition tr ON tr.lifecycle_definition_id = d.id
    AND tr.from_state_id = f.id
    AND tr.event_id = e.id;
