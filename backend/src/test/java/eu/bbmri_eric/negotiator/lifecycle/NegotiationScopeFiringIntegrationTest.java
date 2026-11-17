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
 * Fires an Event at a Negotiation's own Lifecycle end to end, from an id and a Caller, against
 * definition rows this test wrote.
 *
 * <p>Like {@link EventFiringIntegrationTest}, it sits outside {@code lifecycle.firing} and writes
 * the definition rows and both kinds of Definition Version Pin as SQL. Nothing in production writes
 * a Negotiation's pin yet.
 *
 * <p>The subject is the seeded {@code negotiation-1}: IN_PROGRESS, created by 108, with one
 * Resource (row 4, {@code biobank:1:collection:1}) represented by 109. Admin is 101.
 *
 * <p>The State names must exist in the legacy {@code NegotiationState} and {@code
 * NegotiationResourceState} enums, because both Lifecycle Records still resolve their State with
 * {@code valueOf}.
 *
 * <p>{@code @DirtiesContext} runs after every method, for the reasons {@link
 * EventFiringIntegrationTest} gives.
 */
@IntegrationTest(loadTestData = true)
@Import(FiringTestStrategies.class)
@RecordApplicationEvents
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class NegotiationScopeFiringIntegrationTest {

  private static final String NEGOTIATION = "negotiation-1";
  private static final long RESOURCE_ROW_ID = 4L;

  private static final long ADMIN = 101L;
  private static final long REPRESENTATIVE = 109L;
  private static final long CREATOR = 108L;

  private static final String SUBMITTED = "SUBMITTED";
  private static final String MADE_AVAILABLE = "RESOURCE_MADE_AVAILABLE";

  private static final String IN_PROGRESS = "IN_PROGRESS";
  private static final String PAUSED = "PAUSED";
  private static final String CONCLUDED = "CONCLUDED";

  /** The creator or an admin may fire it; a representative may not. */
  private static final String PAUSE = "PAUSE";

  /** A System Event, gated by {@code TERMINAL_AGGREGATION}. */
  private static final String CONCLUDE = "CONCLUDE";

  @Autowired EventFiring firing;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;

  private DefinitionRows rows;

  @BeforeEach
  void setUp() {
    rows = new DefinitionRows(jdbc);
  }

  // ---------------------------------------------------------------- Firing a permitted Event

  @Test
  @DisplayName("a permitted Event moves the Negotiation and appends one Lifecycle Record")
  void fire_whenPermitted_commitsTheMove() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    int recordsBefore = lifecycleRecordsForTheNegotiation();

    EvaluationOutcome outcome = firing.fire(subject(), PAUSE, person(CREATOR));

    assertThat(outcome.permitted()).isTrue();
    assertThat(currentState()).isEqualTo(PAUSED);
    assertThat(lifecycleRecordsForTheNegotiation()).isEqualTo(recordsBefore + 1);
    assertThat(lastLifecycleRecordState()).isEqualTo(PAUSED);
  }

  @Test
  @DisplayName("a permitted Event publishes one Negotiation state change, with no Post")
  void fire_whenPermitted_publishesTheNegotiationStateChange() {
    pinTheNegotiationTo(writeTheNegotiationFlow());

    firing.fire(subject(), PAUSE, admin());

    assertThat(events.stream(NegotiationStateChangeEvent.class))
        .singleElement()
        .satisfies(
            published -> {
              assertThat(published.getNegotiationId()).isEqualTo(NEGOTIATION);
              assertThat(published.getFromState()).isEqualTo(IN_PROGRESS);
              assertThat(published.getToState()).isEqualTo(PAUSED);
              assertThat(published.getEvent()).isEqualTo(PAUSE);
              assertThat(published.getPostId())
                  .as("Event Firing takes no message, so there is no Post to point at")
                  .isNull();
            });
    assertThat(events.stream(ResourceStateChangeEvent.class)).isEmpty();
  }

  // ---------------------------------------------------------------- Sibling Resources

  @Test
  @DisplayName("the System Event concludes once every Resource is in a terminal State")
  void fire_whenEveryResourceHasFinished_concludes() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    pinTheResourceTo(writeTheResourceFlow());
    putTheResourceIn(MADE_AVAILABLE);

    EvaluationOutcome outcome = firing.fire(subject(), CONCLUDE, EvaluationContext.Caller.system());

    assertThat(outcome.permitted()).isTrue();
    assertThat(currentState()).isEqualTo(CONCLUDED);
  }

  @Test
  @DisplayName(
      "a Resource in a non-terminal State of its pinned version holds the Negotiation open")
  void fire_whenAResourceIsStillRunning_isRefused() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    pinTheResourceTo(writeTheResourceFlow());

    EvaluationOutcome outcome = firing.fire(subject(), CONCLUDE, EvaluationContext.Caller.system());

    assertRefused(outcome, FailureCategory.DOMAIN_STATE_CONFLICT, "RESOURCES_STILL_RUNNING");
    assertThat(currentState()).isEqualTo(IN_PROGRESS);
  }

  /**
   * An unpinned link has no graph to say whether its State is terminal, even when an Override wrote
   * it one that a pinned version would call terminal. It has not finished, so it holds the
   * Negotiation open rather than being left out of the count.
   */
  @Test
  @DisplayName("a Resource whose Lifecycle has not started holds the Negotiation open")
  void fire_whenAResourceHasNotStarted_isRefused() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    writeTheResourceFlow();
    putTheResourceIn(MADE_AVAILABLE);

    EvaluationOutcome outcome = firing.fire(subject(), CONCLUDE, EvaluationContext.Caller.system());

    assertRefused(outcome, FailureCategory.DOMAIN_STATE_CONFLICT, "RESOURCES_STILL_RUNNING");
    assertThat(currentState()).isEqualTo(IN_PROGRESS);
  }

  @Test
  @DisplayName("a Resource with no State does not stop the Negotiation's other Events")
  void fire_whenAResourceIsInNoState_stillMovesTheNegotiation() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    putTheResourceIn(null);

    assertThat(firing.fire(subject(), PAUSE, admin()).permitted()).isTrue();
  }

  // ---------------------------------------------------------------- Refusals

  @Test
  @DisplayName("a caller without the Required Authority moves nothing and publishes nothing")
  void fire_whenTheCallerLacksAuthority_isRefused() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    int recordsBefore = lifecycleRecordsForTheNegotiation();

    EvaluationOutcome outcome = firing.fire(subject(), PAUSE, person(REPRESENTATIVE));

    assertRefused(outcome, FailureCategory.AUTHORIZATION, "REQUIRED_AUTHORITY_NOT_HELD");
    assertThat(currentState()).isEqualTo(IN_PROGRESS);
    assertThat(lifecycleRecordsForTheNegotiation()).isEqualTo(recordsBefore);
    assertThat(events.stream(NegotiationStateChangeEvent.class)).isEmpty();
  }

  /**
   * The Negotiation service has never checked Information Requirements, and a requirement names its
   * Event only by name, so one naming a Negotiation Event must not start gating it.
   */
  @Test
  @DisplayName("an Information Requirement naming the Event does not gate a Negotiation")
  void fire_withARequirementNamingTheEvent_isNotGated() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    requireInformationFor(PAUSE);

    assertThat(firing.possibleEvents(subject(), person(CREATOR))).contains(PAUSE);
    assertThat(firing.fire(subject(), PAUSE, person(CREATOR)).permitted()).isTrue();
  }

  // ---------------------------------------------------------------- Possible Events

  @Test
  @DisplayName("Possible Events at Negotiation scope follow the Required Authority")
  void possibleEvents_followTheRequiredAuthority() {
    pinTheNegotiationTo(writeTheNegotiationFlow());

    assertThat(firing.possibleEvents(subject(), person(CREATOR))).containsExactly(PAUSE);
    assertThat(firing.possibleEvents(subject(), person(REPRESENTATIVE))).isEmpty();
    assertThat(events.stream(NegotiationStateChangeEvent.class)).isEmpty();
  }

  // ---------------------------------------------------------------- What cannot be answered

  @Test
  @DisplayName("an unpinned Negotiation is refused by name, not judged against the active version")
  void fire_whenTheNegotiationIsUnpinned_isRefusedByName() {
    writeTheNegotiationFlow();

    assertThatThrownBy(() -> firing.fire(subject(), PAUSE, admin()))
        .isInstanceOf(UnstartedLifecycleException.class)
        .hasMessageContaining("no Definition Version Pin")
        .hasMessageContaining(NEGOTIATION);
  }

  @Test
  @DisplayName("an unknown Negotiation is not found")
  void fire_whenTheNegotiationDoesNotExist_isNotFound() {
    assertThatThrownBy(
            () -> firing.possibleEvents(LifecycleRef.negotiation("no-such-negotiation"), admin()))
        .isInstanceOf(EntityNotFoundException.class);
  }

  // ---------------------------------------------------------------- Fixtures

  private static LifecycleRef subject() {
    return LifecycleRef.negotiation(NEGOTIATION);
  }

  private static EvaluationContext.Caller person(long personId) {
    return EvaluationContext.Caller.person(personId, Set.of());
  }

  private static EvaluationContext.Caller admin() {
    return EvaluationContext.Caller.person(ADMIN, Set.of("ROLE_ADMIN"));
  }

  private static void assertRefused(
      EvaluationOutcome outcome, FailureCategory category, String reason) {
    assertThat(outcome).isInstanceOf(EvaluationOutcome.Refused.class);
    EvaluationOutcome.Refused refused = (EvaluationOutcome.Refused) outcome;
    assertThat(refused.category()).isEqualTo(category);
    assertThat(refused.reasonCode()).isEqualTo(reason);
  }

  private void requireInformationFor(String event) {
    Long accessFormId = jdbc.queryForObject("select min(id) from access_form", Long.class);
    jdbc.update(
        "insert into information_requirement (required_access_form_id, for_event) values (?, ?)",
        accessFormId,
        event);
  }

  private String currentState() {
    return jdbc.queryForObject(
        "select current_state from negotiation where id = ?", String.class, NEGOTIATION);
  }

  private int lifecycleRecordsForTheNegotiation() {
    return jdbc.queryForObject(
        "select count(*) from negotiation_lifecycle_record where negotiation_id = ?",
        Integer.class,
        NEGOTIATION);
  }

  private String lastLifecycleRecordState() {
    return jdbc.queryForObject(
        "select changed_to from negotiation_lifecycle_record where negotiation_id = ?"
            + " order by id desc limit 1",
        String.class,
        NEGOTIATION);
  }

  private void putTheResourceIn(String state) {
    jdbc.update(
        "update negotiation_resource_link set current_state = ?"
            + " where negotiation_id = ? and resource_id = ?",
        state,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  /** Straight SQL, because the mapping declares the column {@code updatable = false}. */
  private void pinTheResourceTo(long versionId) {
    jdbc.update(
        "update negotiation_resource_link set lifecycle_definition_id = ?"
            + " where negotiation_id = ? and resource_id = ?",
        versionId,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  /** Straight SQL, because the mapping declares the column {@code updatable = false}. */
  private void pinTheNegotiationTo(long versionId) {
    jdbc.update(
        "update negotiation set lifecycle_definition_id = ? where id = ?", versionId, NEGOTIATION);
  }

  /**
   * IN_PROGRESS with two ways out: PAUSE for the creator or an admin, and CONCLUDE for the system
   * once every Resource has finished. The version is neither active nor a Global Default, for the
   * reasons {@link EventFiringIntegrationTest} gives.
   */
  private long writeTheNegotiationFlow() {
    long version = rows.writeVersion("firing-test-negotiation", "NEGOTIATION", 1, false, false);
    long inProgress = rows.writeState(version, IN_PROGRESS, true, false);
    long paused = rows.writeState(version, PAUSED, false, false);
    long concluded = rows.writeState(version, CONCLUDED, false, true);

    rows.writeTransition(
        version, inProgress, rows.writeEvent(version, PAUSE), paused, "IS_CREATOR", "IS_ADMIN");
    long concluding =
        rows.writeTransition(
            version, inProgress, rows.writeEvent(version, CONCLUDE), concluded, "SYSTEM");
    rows.writeGuardWiring(version, concluding, "TERMINAL_AGGREGATION", 1);
    return version;
  }

  /** Just enough of a Resource version to say which States are terminal. */
  private long writeTheResourceFlow() {
    long version = rows.writeVersion("firing-test-resource", "RESOURCE", 1, false, false);
    long submitted = rows.writeState(version, SUBMITTED, true, false);
    long madeAvailable = rows.writeState(version, MADE_AVAILABLE, false, true);
    rows.writeTransition(
        version, submitted, rows.writeEvent(version, "MARK_AS_AVAILABLE"), madeAvailable);
    return version;
  }
}
