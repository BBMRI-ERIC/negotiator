package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import eu.bbmri_eric.negotiator.lifecycle.definition.DefinitionResolutionException;
import eu.bbmri_eric.negotiator.lifecycle.firing.EventFiring;
import eu.bbmri_eric.negotiator.lifecycle.firing.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.ResourceStateChangeEvent;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * Spawn, run as the Action of a Negotiation Transition fired through {@link EventFiring}, against
 * definition rows this test wrote.
 *
 * <p>The subject is the seeded {@code negotiation-5}: SUBMITTED, with two Resources whose links
 * hold no State and no pin. {@code biobank:1:collection:2} (row 5) is represented by 109 and {@code
 * biobank:3:collection:1} (row 7) by 105. Admin is 101.
 *
 * <p>The State names must exist in the legacy enums, because both Lifecycle Records still resolve
 * their State with {@code valueOf}.
 *
 * <p>{@code @DirtiesContext} runs after every method because these tests fire Events and write
 * definition rows that resolution reads.
 *
 * <p>Each test first deactivates the versions the migrations seed, so the Global Default it writes
 * is the one Spawn resolves.
 */
@IntegrationTest(loadTestData = true)
@RecordApplicationEvents
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class SpawnIntegrationTest {

  private static final String NEGOTIATION = "negotiation-5";

  private static final long REPRESENTED_ROW_ID = 5L;
  private static final long UNREPRESENTED_ROW_ID = 7L;

  private static final long ADMIN = 101L;

  /** The only representative of the represented Resource. */
  private static final long REPRESENTATIVE = 109L;

  /** The title of the notification a representative gets when a request reaches them. */
  private static final String NEW_REQUEST_TITLE = "New Negotiation Request";

  private static final String SUBMITTED = "SUBMITTED";
  private static final String IN_PROGRESS = "IN_PROGRESS";
  private static final String PAUSED = "PAUSED";

  private static final String CONTACTED = "REPRESENTATIVE_CONTACTED";
  private static final String UNREACHABLE = "REPRESENTATIVE_UNREACHABLE";
  private static final String CHECKING = "CHECKING_AVAILABILITY";

  /** SUBMITTED to IN_PROGRESS, for an admin, with Spawn wired. */
  private static final String APPROVE = "APPROVE";

  /** PAUSED to IN_PROGRESS, for an admin, with Spawn wired. */
  private static final String UNPAUSE = "UNPAUSE";

  @Autowired EventFiring firing;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;

  private DefinitionRows rows;

  @BeforeEach
  void setUp() {
    rows = new DefinitionRows(jdbc);
    rows.retireTheSeed();
    jdbc.update(
        "delete from resource_representative_link where resource_id = ?", UNREPRESENTED_ROW_ID);
  }

  @Test
  @DisplayName("Spawn starts each Resource at whether its representative was reached")
  void approve_startsEachResourceAtWhetherARepresentativeWasReached() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    writeTheResourceFlow(1, true);

    firing.fire(subject(), APPROVE, admin());

    assertThat(stateOf(REPRESENTED_ROW_ID)).isEqualTo(CONTACTED);
    assertThat(stateOf(UNREPRESENTED_ROW_ID)).isEqualTo(UNREACHABLE);
  }

  @Test
  @DisplayName("Spawn pins every Resource to the active version of the Global Default Family")
  void approve_pinsEveryResourceToTheActiveGlobalDefault() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    long active = writeTheResourceFlow(1, true);

    firing.fire(subject(), APPROVE, admin());

    assertThat(pinOf(REPRESENTED_ROW_ID)).isEqualTo(active);
    assertThat(pinOf(UNREPRESENTED_ROW_ID)).isEqualTo(active);
  }

  @Test
  @DisplayName("Spawn announces the representatives it contacted, and no Resource state change")
  void approve_announcesTheContactedRepresentatives() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    writeTheResourceFlow(1, true);

    firing.fire(subject(), APPROVE, admin());

    assertThat(events.stream(ResourceLifecyclesSpawnedEvent.class))
        .singleElement()
        .satisfies(
            spawned -> {
              assertThat(spawned.getNegotiationId()).isEqualTo(NEGOTIATION);
              assertThat(spawned.getContactedRepresentatives()).containsExactly(REPRESENTATIVE);
            });
    assertThat(events.stream(ResourceStateChangeEvent.class)).isEmpty();
  }

  /**
   * The notification is written asynchronously after the commit, so it is read under a bounded
   * wait. The row is what a recipient sees; the mail is sent from it later.
   */
  @Test
  @DisplayName("each representative Spawn contacted is told about the new request once")
  void approve_notifiesEachContactedRepresentativeOnce() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    writeTheResourceFlow(1, true);

    firing.fire(subject(), APPROVE, admin());

    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(
            () -> assertThat(recipientsOf(NEW_REQUEST_TITLE)).containsExactly(REPRESENTATIVE));
  }

  @Test
  @DisplayName("each Resource Spawn starts gets one Lifecycle Record at its start State")
  void approve_appendsOneLifecycleRecordPerStartedResource() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    writeTheResourceFlow(1, true);

    firing.fire(subject(), APPROVE, admin());

    assertThat(lifecycleRecordStatesOf(REPRESENTED_ROW_ID)).containsExactly(CONTACTED);
    assertThat(lifecycleRecordStatesOf(UNREPRESENTED_ROW_ID)).containsExactly(UNREACHABLE);
  }

  /**
   * A resume runs Spawn again. A Resource already running keeps its pin, even to a version that is
   * no longer active, and its State. Only the Resource linked while the Negotiation was paused
   * starts.
   */
  @Test
  @DisplayName("on resume, Spawn starts only the Resources that have not started")
  void unpause_startsOnlyTheResourcesThatHaveNotStarted() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    long retired = writeTheResourceFlow(1, false);
    long active = writeTheResourceFlow(2, true);
    putTheNegotiationIn(PAUSED);
    pinTheResourceTo(REPRESENTED_ROW_ID, retired);
    putTheResourceIn(REPRESENTED_ROW_ID, CHECKING);

    firing.fire(subject(), UNPAUSE, admin());

    assertThat(pinOf(REPRESENTED_ROW_ID)).isEqualTo(retired);
    assertThat(stateOf(REPRESENTED_ROW_ID)).isEqualTo(CHECKING);
    assertThat(lifecycleRecordStatesOf(REPRESENTED_ROW_ID)).isEmpty();
    assertThat(pinOf(UNREPRESENTED_ROW_ID)).isEqualTo(active);
    assertThat(stateOf(UNREPRESENTED_ROW_ID)).isEqualTo(UNREACHABLE);
  }

  @Test
  @DisplayName("a resume that starts nothing announces nothing")
  void unpause_whenEveryResourceIsRunning_announcesNothing() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    long active = writeTheResourceFlow(1, true);
    putTheNegotiationIn(PAUSED);
    for (long row : new long[] {REPRESENTED_ROW_ID, UNREPRESENTED_ROW_ID}) {
      pinTheResourceTo(row, active);
      putTheResourceIn(row, CHECKING);
    }

    assertThat(firing.fire(subject(), UNPAUSE, admin()).permitted()).isTrue();

    assertThat(events.stream(ResourceLifecyclesSpawnedEvent.class)).isEmpty();
  }

  /**
   * The Override can write a State onto a Resource before approval. Spawn pins that Resource but
   * leaves the State alone, and the Resource is not counted as started.
   */
  @Test
  @DisplayName("a Resource the Override gave a State before approval is pinned, not restarted")
  void approve_pinsButDoesNotRestartAResourceTheOverrideGaveAState() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    long active = writeTheResourceFlow(1, true);
    putTheResourceIn(REPRESENTED_ROW_ID, CHECKING);

    firing.fire(subject(), APPROVE, admin());

    assertThat(pinOf(REPRESENTED_ROW_ID)).isEqualTo(active);
    assertThat(stateOf(REPRESENTED_ROW_ID)).isEqualTo(CHECKING);
    assertThat(events.stream(ResourceLifecyclesSpawnedEvent.class))
        .singleElement()
        .satisfies(spawned -> assertThat(spawned.getContactedRepresentatives()).isEmpty());
  }

  /**
   * A Resource definition without the Well-known start State starts its Resources at its own
   * initial State.
   */
  @Test
  @DisplayName("without the Well-known start State, Spawn starts a Resource at the initial State")
  void approve_whenTheDefinitionLacksTheWellKnownState_startsAtTheInitialState() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    long version = rows.writeVersion("spawn-test-bare-resource", "RESOURCE", 1, true, true);
    long checking = rows.writeState(version, CHECKING, true, false);
    long available = rows.writeState(version, "RESOURCE_AVAILABLE", false, true);
    rows.writeTransition(version, checking, rows.writeEvent(version, "MARK"), available);

    firing.fire(subject(), APPROVE, admin());

    assertThat(stateOf(REPRESENTED_ROW_ID)).isEqualTo(CHECKING);
    assertThat(stateOf(UNREPRESENTED_ROW_ID)).isEqualTo(CHECKING);
  }

  @Test
  @DisplayName("when no Resource version resolves, the approval is undone and nothing starts")
  void approve_whenNoResourceVersionResolves_undoesTheMove() {
    pinTheNegotiationTo(writeTheNegotiationFlow());
    writeTheResourceFlow(1, false);

    assertThatThrownBy(() -> firing.fire(subject(), APPROVE, admin()))
        .isInstanceOf(DefinitionResolutionException.class);

    assertThat(negotiationState()).isEqualTo(SUBMITTED);
    for (long row : new long[] {REPRESENTED_ROW_ID, UNREPRESENTED_ROW_ID}) {
      assertThat(pinOf(row)).isNull();
      assertThat(stateOf(row)).isNull();
    }
    assertThat(events.stream(ResourceLifecyclesSpawnedEvent.class)).isEmpty();
  }

  // ---------------------------------------------------------------- Fixtures

  private static LifecycleRef subject() {
    return LifecycleRef.negotiation(NEGOTIATION);
  }

  private static EvaluationContext.Caller admin() {
    return EvaluationContext.Caller.person(ADMIN, Set.of("ROLE_ADMIN"));
  }

  private String stateOf(long resourceRowId) {
    return jdbc.queryForObject(
        "select current_state from negotiation_resource_link"
            + " where negotiation_id = ? and resource_id = ?",
        String.class,
        NEGOTIATION,
        resourceRowId);
  }

  private Long pinOf(long resourceRowId) {
    return jdbc.queryForObject(
        "select lifecycle_definition_id from negotiation_resource_link"
            + " where negotiation_id = ? and resource_id = ?",
        Long.class,
        NEGOTIATION,
        resourceRowId);
  }

  private void pinTheNegotiationTo(long versionId) {
    jdbc.update(
        "update negotiation set lifecycle_definition_id = ? where id = ?", versionId, NEGOTIATION);
  }

  private List<Long> recipientsOf(String title) {
    return jdbc.queryForList(
        "select recipient_id from notification where negotiation_id = ? and title = ?",
        Long.class,
        NEGOTIATION,
        title);
  }

  private String negotiationState() {
    return jdbc.queryForObject(
        "select current_state from negotiation where id = ?", String.class, NEGOTIATION);
  }

  private List<String> lifecycleRecordStatesOf(long resourceRowId) {
    return jdbc.queryForList(
        "select changed_to from negotiation_resource_lifecycle_record"
            + " where negotiation_id = ? and resource_id = ? order by id",
        String.class,
        NEGOTIATION,
        resourceRowId);
  }

  private void putTheNegotiationIn(String state) {
    jdbc.update("update negotiation set current_state = ? where id = ?", state, NEGOTIATION);
  }

  private void putTheResourceIn(long resourceRowId, String state) {
    jdbc.update(
        "update negotiation_resource_link set current_state = ?"
            + " where negotiation_id = ? and resource_id = ?",
        state,
        NEGOTIATION,
        resourceRowId);
  }

  private void pinTheResourceTo(long resourceRowId, long versionId) {
    jdbc.update(
        "update negotiation_resource_link set lifecycle_definition_id = ?"
            + " where negotiation_id = ? and resource_id = ?",
        versionId,
        NEGOTIATION,
        resourceRowId);
  }

  /**
   * SUBMITTED to IN_PROGRESS on APPROVE and PAUSED to IN_PROGRESS on UNPAUSE, both for an admin and
   * both running Spawn. Neither active nor a Global Default, because nothing here resolves a
   * Negotiation version.
   */
  private long writeTheNegotiationFlow() {
    long version = rows.writeVersion("spawn-test-negotiation", "NEGOTIATION", 1, false, false);
    long submitted = rows.writeState(version, SUBMITTED, true, false);
    long inProgress = rows.writeState(version, IN_PROGRESS, false, false);
    long paused = rows.writeState(version, PAUSED, false, false);
    long approving =
        rows.writeTransition(
            version, submitted, rows.writeEvent(version, APPROVE), inProgress, "IS_ADMIN");
    rows.writeActionWiring(approving, "SPAWN_RESOURCE_LIFECYCLES", null, 1);
    long resuming =
        rows.writeTransition(
            version, paused, rows.writeEvent(version, UNPAUSE), inProgress, "IS_ADMIN");
    rows.writeActionWiring(resuming, "SPAWN_RESOURCE_LIFECYCLES", null, 1);
    return version;
  }

  /**
   * A version of the Global Default Family with both Well-known start States. New Resource work
   * resolves to it while it is active.
   */
  private long writeTheResourceFlow(int number, boolean active) {
    long version = rows.writeVersion("spawn-test-resource", "RESOURCE", number, active, true);
    long submitted = rows.writeState(version, SUBMITTED, true, false);
    long contacted = rows.writeState(version, CONTACTED, false, false);
    rows.writeState(version, UNREACHABLE, false, false);
    long checking = rows.writeState(version, CHECKING, false, false);
    rows.writeTransition(version, submitted, rows.writeEvent(version, "CONTACT"), contacted);
    rows.writeTransition(version, contacted, rows.writeEvent(version, "CHECK"), checking);
    return version;
  }
}
