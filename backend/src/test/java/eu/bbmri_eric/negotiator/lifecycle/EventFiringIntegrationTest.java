package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.lifecycle.evaluation.EvaluationOutcome;
import eu.bbmri_eric.negotiator.lifecycle.firing.EventFiring;
import eu.bbmri_eric.negotiator.lifecycle.firing.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.firing.UnstartedLifecycleException;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import eu.bbmri_eric.negotiator.lifecycle.graph.FailureCategory;
import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationStateChangeEvent;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.ResourceStateChangeEvent;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * Fires an Event end to end, from two ids and a Caller, with a real Guard chain and Action chain
 * running against rows this test wrote.
 *
 * <p>The class sits outside {@code lifecycle.firing} so it can reach only the module's public
 * types: {@link EventFiring}, {@link LifecycleRef}, {@link UnstartedLifecycleException} and the
 * {@code graph} types. If it compiles, those types are enough to drive a Lifecycle.
 *
 * <p>The definition rows and the Definition Version Pin are written as SQL, because the definition
 * entities are package private. Writing the pin this way does not show how production writes one:
 * Spawn does.
 *
 * <p>The subject is the seeded Negotiation {@code negotiation-1} and its Resource {@code
 * biobank:1:collection:1}. It is the only seeded pair whose Negotiation is IN_PROGRESS and whose
 * representatives (109, 103), creator (108) and admin (101) are different people, so each Required
 * Authority rule can fail on its own.
 *
 * <p>{@code @DirtiesContext} runs after every method because these tests fire Events and write
 * Information Requirements. Flyway cleans and migrates on every context build, which restores the
 * seed and empties the definition tables. The Information Requirement lookup is global, so one
 * leftover row would block an Event for the rest of the run.
 */
@IntegrationTest(loadTestData = true)
@Import(FiringTestStrategies.class)
@RecordApplicationEvents
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class EventFiringIntegrationTest {

  private static final String NEGOTIATION = "negotiation-1";

  /** The Resource's {@code source_id}, which is what every Lifecycle path keys on. */
  private static final String RESOURCE = "biobank:1:collection:1";

  private static final long RESOURCE_ROW_ID = 4L;
  private static final long ANOTHER_RESOURCE_ROW_ID = 5L;

  private static final long ADMIN = 101L;
  private static final long REPRESENTATIVE = 109L;
  private static final long CREATOR = 108L;

  private static final String INITIAL = "SUBMITTED";

  private static final String CONTACTED = "REPRESENTATIVE_CONTACTED";
  private static final String CHECKING = "CHECKING_AVAILABILITY";

  /** Permitted for anyone, with a Guard chain to pass and an Action chain to run. */
  private static final String CONTACT = "CONTACT";

  /** Permitted for an admin alone, so every other caller is refused on authority. */
  private static final String ADMIN_ONLY = "CHECK_AVAILABILITY";

  /** Reachable and authorised, and refused by its Guard every time. */
  private static final String GUARDED = "LOCKED";

  private static final String ROLE_ADMIN = "ROLE_ADMIN";

  @Autowired EventFiring firing;
  @Autowired JdbcTemplate jdbc;
  @Autowired FiringTestStrategies.Recorder recorder;
  @Autowired ApplicationEvents events;

  private DefinitionRows rows;

  /**
   * No cleanup is needed. {@code @DirtiesContext} rebuilds the context after every method, and
   * Flyway empties the definition tables on every build.
   */
  @BeforeEach
  void startWithAnEmptyLog() {
    rows = new DefinitionRows(jdbc);
    recorder.clear();
  }

  // ---------------------------------------------------------------- Possible Events

  @Test
  @DisplayName("Possible Events for a real Resource, from ids and a Caller alone")
  void possibleEvents_fromIdsAndACallerAlone() {
    pinTheResourceTo(writeTheResourceFlow());

    Set<String> offered = firing.possibleEvents(subject(), person(REPRESENTATIVE));

    assertThat(offered)
        .as(
            "exactly what this caller may act on from %s: not the admin-only Event, and not the"
                + " one whose Guard refuses",
            INITIAL)
        .containsExactly(CONTACT);
  }

  @Test
  @DisplayName("an Event blocked by its Guard is left out of the listing rather than offered")
  void possibleEvents_omitsAnEventItsGuardRefuses() {
    pinTheResourceTo(writeTheResourceFlow());

    assertThat(firing.possibleEvents(subject(), person(REPRESENTATIVE)))
        .as("the refusing Guard's Event is reachable and authorised, and still must not appear")
        .doesNotContain(GUARDED);
  }

  @Test
  @DisplayName("an Event the caller has no Required Authority for is left out of the listing")
  void possibleEvents_omitsAnEventTheCallerMayNotFire() {
    pinTheResourceTo(writeTheResourceFlow());

    assertThat(firing.possibleEvents(subject(), person(REPRESENTATIVE))).doesNotContain(ADMIN_ONLY);
    assertThat(firing.possibleEvents(subject(), admin()))
        .as("and is offered to the caller who does hold it")
        .contains(ADMIN_ONLY);
  }

  @Test
  @DisplayName("Possible Events and the real gate agree, for the same subject and Caller")
  void possibleEvents_andTheGate_agree() {
    long version = writeTheResourceFlow();
    pinTheResourceTo(version);
    EvaluationContext.Caller caller = person(REPRESENTATIVE);

    Set<String> offered = firing.possibleEvents(subject(), caller);

    assertThat(offered).isNotEmpty();
    for (String event : everyEventTheGraphDeclares(version)) {
      boolean permitted = firing.fire(subject(), event, caller).permitted();
      assertThat(permitted)
          .as(
              "the listing %s '%s', so the gate must %s it",
              offered.contains(event) ? "offered" : "withheld",
              event,
              offered.contains(event) ? "permit" : "refuse")
          .isEqualTo(offered.contains(event));
      putTheResourceIn(INITIAL);
    }
  }

  // ---------------------------------------------------------------- Firing a permitted Event

  @Test
  @DisplayName("a permitted Event writes the new State, appends one record, and runs the chain")
  void fire_whenPermitted_commitsTheMoveAndRunsTheActions() {
    long version = writeTheResourceFlow();
    pinTheResourceTo(version);
    int recordsBefore = lifecycleRecordsForTheResource();

    EvaluationOutcome outcome = firing.fire(subject(), CONTACT, person(REPRESENTATIVE));

    assertThat(outcome.permitted()).isTrue();
    assertThat(currentState()).as("State A, Event, State B").isEqualTo(CONTACTED);
    assertThat(lifecycleRecordsForTheResource())
        .as("exactly one Lifecycle Record, not none and not one per Action")
        .isEqualTo(recordsBefore + 1);
    assertThat(lastLifecycleRecordState()).isEqualTo(CONTACTED);
    assertThat(lastLifecycleRecordVersion())
        .as("the Record references the State in the pinned Definition Version")
        .isEqualTo(version);
  }

  @Test
  @DisplayName("the Guard chain runs definition-wide entries first, then the Transition's")
  void fire_whenPermitted_runsTheGuardChainInTheCompiledOrder() {
    pinTheResourceTo(writeTheResourceFlow());

    firing.fire(subject(), CONTACT, person(REPRESENTATIVE));

    assertThat(recorder.ran())
        .as("the two Guard scopes arrive as one chain, definition-wide first")
        .startsWith(FiringTestStrategies.DEFINITION_WIDE, FiringTestStrategies.TRANSITION_SCOPED);
  }

  @Test
  @DisplayName("the Action chain runs after the commit, in configured order")
  void fire_whenPermitted_runsTheActionChainInOrderAfterTheGuards() {
    pinTheResourceTo(writeTheResourceFlow());

    firing.fire(subject(), CONTACT, person(REPRESENTATIVE));

    assertThat(recorder.ran())
        .as("Guards before Actions, and the two Action rows in their sort_order")
        .containsExactly(
            FiringTestStrategies.DEFINITION_WIDE,
            FiringTestStrategies.TRANSITION_SCOPED,
            "first-action",
            "second-action");
  }

  @Test
  @DisplayName("a permitted Event publishes one Resource state change, as the old path does")
  void fire_whenPermitted_publishesTheResourceStateChange() {
    pinTheResourceTo(writeTheResourceFlow());

    firing.fire(subject(), CONTACT, person(REPRESENTATIVE));

    assertThat(events.stream(ResourceStateChangeEvent.class))
        .singleElement()
        .satisfies(
            published -> {
              assertThat(published.getNegotiationId()).isEqualTo(NEGOTIATION);
              assertThat(published.getResourceId())
                  .as("the source id, as every Lifecycle path names a Resource")
                  .isEqualTo(RESOURCE);
              assertThat(published.getFromState()).isEqualTo(INITIAL);
              assertThat(published.getToState()).isEqualTo(CONTACTED);
              assertThat(published.getEvent()).isEqualTo(CONTACT);
            });
    assertThat(events.stream(NegotiationStateChangeEvent.class))
        .as("a Resource move is not a Negotiation move")
        .isEmpty();
  }

  @Test
  @DisplayName("a refused Event publishes nothing")
  void fire_whenRefused_publishesNothing() {
    pinTheResourceTo(writeTheResourceFlow());

    firing.fire(subject(), GUARDED, person(REPRESENTATIVE));
    firing.fire(subject(), ADMIN_ONLY, person(CREATOR));

    assertThat(events.stream(ResourceStateChangeEvent.class)).isEmpty();
  }

  @Test
  @DisplayName("listing Possible Events publishes nothing")
  void possibleEvents_publishesNothing() {
    pinTheResourceTo(writeTheResourceFlow());

    firing.possibleEvents(subject(), admin());

    assertThat(events.stream(ResourceStateChangeEvent.class)).isEmpty();
  }

  // ---------------------------------------------------------------- Firing a refused Event

  @Test
  @DisplayName("a Guard's refusal writes nothing and reaches the caller as 409 with its reason")
  void fire_whenAGuardRefuses_writesNothingAndCarriesTheReasonOut() {
    pinTheResourceTo(writeTheResourceFlow());
    int recordsBefore = lifecycleRecordsForTheResource();

    EvaluationOutcome outcome = firing.fire(subject(), GUARDED, person(REPRESENTATIVE));

    assertRefused(
        outcome, FailureCategory.DOMAIN_STATE_CONFLICT, FiringTestStrategies.REFUSAL_REASON);
    assertNothingMoved(recordsBefore);
    assertThat(recorder.ran())
        .as("the refusing Guard ran; no Action did")
        .containsExactly(FiringTestStrategies.DEFINITION_WIDE, FiringTestStrategies.REFUSING);
  }

  @Test
  @DisplayName("a caller without the Required Authority is refused before any Guard runs")
  void fire_whenTheCallerLacksAuthority_isRefusedFirstAndWritesNothing() {
    pinTheResourceTo(writeTheResourceFlow());
    int recordsBefore = lifecycleRecordsForTheResource();

    EvaluationOutcome outcome = firing.fire(subject(), ADMIN_ONLY, person(CREATOR));

    assertRefused(outcome, FailureCategory.AUTHORIZATION, "REQUIRED_AUTHORITY_NOT_HELD");
    assertNothingMoved(recordsBefore);
    assertThat(recorder.ran())
        .as("Required Authority is the first stage, so not even a definition-wide Guard runs")
        .isEmpty();
  }

  @Test
  @DisplayName("an Event with no Transition from this State is refused without moving anything")
  void fire_whenNoTransitionLeavesThisState_isRefused() {
    pinTheResourceTo(writeTheResourceFlow());
    putTheResourceIn(CHECKING);
    int recordsBefore = lifecycleRecordsForTheResource();

    EvaluationOutcome outcome = firing.fire(subject(), CONTACT, person(REPRESENTATIVE));

    assertRefused(outcome, FailureCategory.NO_TRANSITION, "NO_TRANSITION_FOR_EVENT");
    assertThat(currentState()).isEqualTo(CHECKING);
    assertThat(lifecycleRecordsForTheResource()).isEqualTo(recordsBefore);
  }

  @Test
  @DisplayName("an Event the graph does not declare at all is refused as an unknown Event")
  void fire_whenTheGraphDoesNotDeclareTheEvent_isRefused() {
    pinTheResourceTo(writeTheResourceFlow());

    EvaluationOutcome outcome = firing.fire(subject(), "NO_SUCH_EVENT", admin());

    assertRefused(outcome, FailureCategory.NO_TRANSITION, "UNKNOWN_EVENT");
    assertThat(currentState()).isEqualTo(INITIAL);
  }

  // ---------------------------------------------------------------- The Information Requirement
  // stage

  @Test
  @DisplayName("an Event with an unmet Requirement is refused as 422, and nothing moves")
  void fire_withAnUnmetRequirement_isRefusedAsUnmetRequirement() {
    pinTheResourceTo(writeTheResourceFlow());
    requireInformationFor(CONTACT);
    int recordsBefore = lifecycleRecordsForTheResource();

    EvaluationOutcome outcome = firing.fire(subject(), CONTACT, person(REPRESENTATIVE));

    assertRefused(
        outcome, FailureCategory.UNMET_REQUIREMENT, "INFORMATION_REQUIREMENT_NOT_SATISFIED");
    assertNothingMoved(recordsBefore);
  }

  @Test
  @DisplayName("a Submission for this Resource and Negotiation satisfies it")
  void fire_withARequirementAndASubmission_isPermitted() {
    pinTheResourceTo(writeTheResourceFlow());
    submitInformationFor(requireInformationFor(CONTACT), RESOURCE_ROW_ID);

    assertThat(firing.fire(subject(), CONTACT, person(REPRESENTATIVE)).permitted()).isTrue();
    assertThat(currentState()).isEqualTo(CONTACTED);
  }

  /**
   * The current check does not match a Submission to its Requirement, and this test keeps that
   * behaviour on purpose. {@code
   * ResourceInformationRequirementGateTest#submissionAgainstADifferentRequirement_satisfiesTheGate}
   * asserts the same on the old path. Qualifying Submission will change it.
   */
  @Test
  @DisplayName("a Submission against a different Requirement satisfies it, as on the old path")
  void fire_withASubmissionAgainstAnotherRequirement_isPermitted() {
    pinTheResourceTo(writeTheResourceFlow());
    requireInformationFor(CONTACT);
    submitInformationFor(requireInformationFor(ADMIN_ONLY), RESOURCE_ROW_ID);

    assertThat(firing.fire(subject(), CONTACT, person(REPRESENTATIVE)).permitted()).isTrue();
  }

  @Test
  @DisplayName("a Submission for a different Resource does not satisfy it, as on the old path")
  void fire_withASubmissionForAnotherResource_isRefused() {
    pinTheResourceTo(writeTheResourceFlow());
    submitInformationFor(requireInformationFor(CONTACT), ANOTHER_RESOURCE_ROW_ID);

    assertRefused(
        firing.fire(subject(), CONTACT, person(REPRESENTATIVE)),
        FailureCategory.UNMET_REQUIREMENT,
        "INFORMATION_REQUIREMENT_NOT_SATISFIED");
  }

  @Test
  @DisplayName("an Event no Requirement names is ungated")
  void fire_withARequirementOnAnotherEvent_isPermitted() {
    pinTheResourceTo(writeTheResourceFlow());
    requireInformationFor(ADMIN_ONLY);

    assertThat(firing.fire(subject(), CONTACT, person(REPRESENTATIVE)).permitted()).isTrue();
  }

  @Test
  @DisplayName("the Requirement stage gates the listing too, so the two still agree")
  void possibleEvents_withAnUnmetRequirement_omitsTheGatedEvent() {
    pinTheResourceTo(writeTheResourceFlow());
    requireInformationFor(CONTACT);

    assertThat(firing.possibleEvents(subject(), person(REPRESENTATIVE))).doesNotContain(CONTACT);
  }

  // ---------------------------------------------------------------- Possible Events as if every
  // requirement were met

  @Test
  @DisplayName(
      "an Event blocked only by an unmet Requirement is possible once requirements are met")
  void possibleEventsIfRequirementsMet_listsAnEventBlockedOnlyByAnUnmetRequirement() {
    pinTheResourceTo(writeTheResourceFlow());
    requireInformationFor(CONTACT);

    assertThat(firing.possibleEvents(subject(), person(REPRESENTATIVE))).doesNotContain(CONTACT);
    assertThat(firing.possibleEventsIfRequirementsMet(subject(), person(REPRESENTATIVE)))
        .containsExactly(CONTACT);
  }

  @Test
  @DisplayName("Required Authority and Guards still leave Events out once requirements are met")
  void possibleEventsIfRequirementsMet_stillLeavesOutWhatAuthorityOrAGuardRefuses() {
    pinTheResourceTo(writeTheResourceFlow());
    requireInformationFor(ADMIN_ONLY);
    requireInformationFor(GUARDED);

    assertThat(firing.possibleEventsIfRequirementsMet(subject(), person(REPRESENTATIVE)))
        .as("the admin-only Event fails on authority, the guarded one on its Guard")
        .containsExactly(CONTACT);
  }

  @Test
  @DisplayName("Possible Events once requirements are met publish nothing and run no Action")
  void possibleEventsIfRequirementsMet_writesNothing() {
    pinTheResourceTo(writeTheResourceFlow());
    requireInformationFor(CONTACT);
    int recordsBefore = lifecycleRecordsForTheResource();

    firing.possibleEventsIfRequirementsMet(subject(), person(REPRESENTATIVE));

    assertNothingMoved(recordsBefore);
    assertThat(events.stream(ResourceStateChangeEvent.class)).isEmpty();
  }

  @Test
  @DisplayName("Possible Events once requirements are met refuse an unpinned Lifecycle by name")
  void possibleEventsIfRequirementsMet_whenTheLifecycleIsUnpinned_isRefusedByName() {
    writeTheResourceFlow();
    jdbc.update(
        "update negotiation_resource_link set lifecycle_definition_id = null"
            + " where negotiation_id = ? and resource_id = ?",
        NEGOTIATION,
        RESOURCE_ROW_ID);

    assertThatThrownBy(() -> firing.possibleEventsIfRequirementsMet(subject(), admin()))
        .isInstanceOf(UnstartedLifecycleException.class)
        .hasMessageContaining("no Definition Version Pin")
        .hasMessageContaining(RESOURCE);
  }

  @Test
  @DisplayName(
      "Possible Events once requirements are met treat a pinned link in no State as broken")
  void possibleEventsIfRequirementsMet_whenAPinnedResourceIsInNoState_isBrokenData() {
    pinTheResourceTo(writeTheResourceFlow());
    putTheResourceIn(null);

    assertThatThrownBy(() -> firing.possibleEventsIfRequirementsMet(subject(), admin()))
        .isExactlyInstanceOf(IllegalStateException.class)
        .hasMessageContaining("in no State");
  }

  // ---------------------------------------------------------------- What cannot be answered

  @Test
  @DisplayName(
      "an unpinned Resource Lifecycle is refused by name, not judged against the active version")
  void fire_whenTheLifecycleIsUnpinned_isRefusedByName() {
    writeTheResourceFlow();
    jdbc.update(
        "update negotiation_resource_link set lifecycle_definition_id = null"
            + " where negotiation_id = ? and resource_id = ?",
        NEGOTIATION,
        RESOURCE_ROW_ID);

    assertThatThrownBy(() -> firing.possibleEvents(subject(), admin()))
        .isInstanceOf(UnstartedLifecycleException.class)
        .hasMessageContaining("no Definition Version Pin")
        .hasMessageContaining(RESOURCE);
  }

  /**
   * Spawn writes the pin and the first State together, so a pinned link with no State is broken
   * data, not a Lifecycle that has yet to start. It fails as a server fault rather than taking the
   * Unstarted Lifecycle's 404 or empty listing.
   */
  @Test
  @DisplayName("a pinned Resource in no State is broken data, not an Unstarted Lifecycle")
  void fire_whenAPinnedResourceIsInNoState_isBrokenData() {
    pinTheResourceTo(writeTheResourceFlow());
    putTheResourceIn(null);

    assertThatThrownBy(() -> firing.possibleEvents(subject(), admin()))
        .isExactlyInstanceOf(IllegalStateException.class)
        .hasMessageContaining("in no State")
        .hasMessageContaining(RESOURCE);
    assertThatThrownBy(() -> firing.fire(subject(), CONTACT, admin()))
        .isExactlyInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("a Resource whose Negotiation is in no State is broken data")
  void fire_whenTheParentNegotiationIsInNoState_isBrokenData() {
    pinTheResourceTo(writeTheResourceFlow());
    jdbc.update("update negotiation set current_state = null where id = ?", NEGOTIATION);

    assertThatThrownBy(() -> firing.possibleEvents(subject(), admin()))
        .isExactlyInstanceOf(IllegalStateException.class)
        .hasMessageContaining("in no State")
        .hasMessageContaining(NEGOTIATION);
  }

  @Test
  @DisplayName("a Resource that is not part of the Negotiation is not found")
  void fire_whenTheResourceIsNotLinked_isNotFound() {
    pinTheResourceTo(writeTheResourceFlow());

    assertThatThrownBy(
            () ->
                firing.possibleEvents(
                    LifecycleRef.resource(NEGOTIATION, "biobank:1:collection:unlinked"), admin()))
        .isInstanceOf(EntityNotFoundException.class);
  }

  // ---------------------------------------------------------------- Fixtures

  private LifecycleRef subject() {
    return LifecycleRef.resource(NEGOTIATION, RESOURCE);
  }

  private static EvaluationContext.Caller person(long personId) {
    return EvaluationContext.Caller.person(personId, Set.of());
  }

  private static EvaluationContext.Caller admin() {
    return EvaluationContext.Caller.person(ADMIN, Set.of(ROLE_ADMIN));
  }

  private void assertRefused(EvaluationOutcome outcome, FailureCategory category, String reason) {
    assertThat(outcome).isInstanceOf(EvaluationOutcome.Refused.class);
    EvaluationOutcome.Refused refused = (EvaluationOutcome.Refused) outcome;
    assertThat(refused.category()).isEqualTo(category);
    assertThat(refused.reasonCode()).isEqualTo(reason);
  }

  private void assertNothingMoved(int recordsBefore) {
    assertThat(currentState()).as("the State is unchanged").isEqualTo(INITIAL);
    assertThat(lifecycleRecordsForTheResource())
        .as("no Lifecycle Record was appended")
        .isEqualTo(recordsBefore);
    assertThat(recorder.ran()).as("no Action ran").doesNotContain("first-action", "second-action");
  }

  private String currentState() {
    return jdbc.queryForObject(
        "select current_state from negotiation_resource_link"
            + " where negotiation_id = ? and resource_id = ?",
        String.class,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  private void putTheResourceIn(String state) {
    jdbc.update(
        "update negotiation_resource_link set current_state = ?"
            + " where negotiation_id = ? and resource_id = ?",
        state,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  private int lifecycleRecordsForTheResource() {
    return jdbc.queryForObject(
        "select count(*) from negotiation_resource_lifecycle_record"
            + " where negotiation_id = ? and resource_id = ?",
        Integer.class,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  private String lastLifecycleRecordState() {
    return jdbc.queryForObject(
        "select s.name from negotiation_resource_lifecycle_record r"
            + " join state s on s.id = r.state_id"
            + " where r.negotiation_id = ? and r.resource_id = ? order by r.id desc limit 1",
        String.class,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  private long lastLifecycleRecordVersion() {
    return jdbc.queryForObject(
        "select s.lifecycle_definition_id from negotiation_resource_lifecycle_record r"
            + " join state s on s.id = r.state_id"
            + " where r.negotiation_id = ? and r.resource_id = ? order by r.id desc limit 1",
        Long.class,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  private List<String> everyEventTheGraphDeclares(long versionId) {
    return jdbc.queryForList(
        "select name from event where lifecycle_definition_id = ? order by name",
        String.class,
        versionId);
  }

  private long requireInformationFor(String event) {
    Long accessFormId = jdbc.queryForObject("select min(id) from access_form", Long.class);
    return jdbc.queryForObject(
        "insert into information_requirement (required_access_form_id, for_event)"
            + " values (?, ?) returning id",
        Long.class,
        accessFormId,
        event);
  }

  private void submitInformationFor(long requirementId, long resourceRowId) {
    jdbc.update(
        "insert into information_submission (requirement_id, resource_id, negotiation_id, payload)"
            + " values (?, ?, ?, cast(? as json))",
        requirementId,
        resourceRowId,
        NEGOTIATION,
        "{}");
  }

  /** Writes the pin straight onto the link row, as a test fixture rather than through Spawn. */
  private void pinTheResourceTo(long versionId) {
    jdbc.update(
        "update negotiation_resource_link set lifecycle_definition_id = ?"
            + " where negotiation_id = ? and resource_id = ?",
        versionId,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  /**
   * A small Resource-scope graph with one of everything the gate needs: a permitted Transition
   * carrying both Guard scopes and a two-row Action chain, a Transition only an admin may fire, and
   * a Transition whose Guard always refuses.
   *
   * <p>The version is neither active nor the Global Default. Firing reads the Definition Version
   * Pin off the link row, and {@code graphFor} never checks whether a version is active. {@code
   * uq_lifecycle_definition_global_default} is unique over the whole table, so claiming the Global
   * Default flag would collide with any seeded Global Default.
   */
  private long writeTheResourceFlow() {
    long version = rows.writeVersion("firing-test-flow", "RESOURCE", 1, false, false);
    long submitted = rows.writeState(version, INITIAL, true, false);
    long contacted = rows.writeState(version, CONTACTED, false, false);
    long checking = rows.writeState(version, CHECKING, false, false);

    long contact = rows.writeEvent(version, CONTACT);
    long adminOnly = rows.writeEvent(version, ADMIN_ONLY);
    long guarded = rows.writeEvent(version, GUARDED);

    long contacting =
        rows.writeTransition(version, submitted, contact, contacted, "IS_REPRESENTATIVE");
    rows.writeTransition(version, submitted, adminOnly, checking, "IS_ADMIN");
    long locking = rows.writeTransition(version, submitted, guarded, checking, "IS_REPRESENTATIVE");

    rows.writeGuardWiring(version, null, FiringTestStrategies.DEFINITION_WIDE, 1);
    rows.writeGuardWiring(version, contacting, FiringTestStrategies.TRANSITION_SCOPED, 1);
    rows.writeGuardWiring(version, locking, FiringTestStrategies.REFUSING, 1);

    String action = FiringTestStrategies.RECORDING_ACTION;
    rows.writeActionWiring(contacting, action, "{\"label\":\"first-action\"}", 1);
    rows.writeActionWiring(contacting, action, "{\"label\":\"second-action\"}", 2);
    return version;
  }
}
