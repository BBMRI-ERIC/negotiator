# Negotiation lifecycle management

<!-- TOC -->

* [Negotiation lifecycle management](#negotiation-lifecycle-management)
    * [Intro](#intro)
    * [Usage](#usage)
    * [Implementation](#implementation)
        * [Configuration](#configuration)

<!-- TOC -->

## Intro

The Negotiator features mechanisms for 2 finite state machines.
One for manipulating the lifecycle of each Negotiation, and the second
one is for managing the lifecycle of individual Resources that are a part of a Negotiation.
Here is an example of what a basic state machine in the context of Negotiation Lifecycle can look
like:

![State machine example](negotiation_state_machine.png)

## Usage

Interactions with the state machine are currently handled only via the REST API.
This means that the entire lifecycle is represented in a machine-readable way enabling automated
interactions.

## Implementation

Each Lifecycle runs against a Definition Version: a versioned set of States, Events and Transitions,
with the Required Authority, Guards and Actions wired to them, stored in the database. A Negotiation
and each of its Resources carry a Definition Version Pin, the version they were started under, and
every move is judged against that version, even after a newer one is published.

Firing an Event goes through one Evaluation Pipeline: Required Authority (who may fire it), then
the Information Requirements on the Event, then the Guards (for a Resource, the Negotiation must be
`IN_PROGRESS`). The Transition Evaluator judges the move and lists the Possible Events with the same
pipeline, so an Event the caller is offered is one they can fire, and an Event they cannot fire,
for example one waiting for an Information Requirement form, is not offered. A permitted move writes
the new State and a Lifecycle Record in one transaction, runs the Transition's Actions (such as
starting the Resource Lifecycles when a Negotiation is approved) and publishes the state change that
notifications and webhooks react to.

An administrator setting a Resource's State directly (an Override) writes through the same code,
without any of the gates, and is recorded under the Override Event `OVERRIDE`.

### Configuration

The Negotiator ships one Definition Version per Lifecycle, seeded by the database migrations:
`default-negotiation` v1 for Negotiations and `default-resource` v1 for Resources. New Negotiations
and Resources are pinned to the active version of their family. There is no API or UI for editing
the definitions yet.
