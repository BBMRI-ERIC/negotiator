-- What the API and the UI show for a State or an Event besides its name. The Lifecycle enums carry
-- a label and a description for every State and Event, and their declaration order gives the
-- Resource States a progress order that the API returns as ordinal. These columns take over that
-- information, so it lives with the Definition Version.

-- An Event is offered to people as a button, so like a State it needs a label. The table is
-- still empty when this runs, because nothing writes definition rows before the seed that follows.
ALTER TABLE event
    ADD COLUMN label VARCHAR(255) NOT NULL;

ALTER TABLE event
    ADD COLUMN description TEXT;

ALTER TABLE state
    ADD COLUMN description TEXT;

-- How far a State sits along its Lifecycle, lowest first. Nullable, because a State has a place in
-- the graph without one, and nothing reads it for a Negotiation State.
ALTER TABLE state
    ADD COLUMN progress_order INTEGER;
