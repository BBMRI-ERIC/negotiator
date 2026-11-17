package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;

import eu.bbmri_eric.negotiator.governance.resource.ResourceService;
import eu.bbmri_eric.negotiator.lifecycle.firing.EventFiring;
import eu.bbmri_eric.negotiator.lifecycle.firing.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import eu.bbmri_eric.negotiator.negotiation.dto.UpdateResourcesDTO;
import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationStateChangeEvent;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.ResourceStateChangeEvent;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Feedback: once a Resource State write commits, the Negotiation's System Events are tried again
 * from its current State, as the system, so a Negotiation whose Resources have all finished
 * concludes by itself.
 *
 * <p>The subject is the seeded {@code negotiation-1}: IN_PROGRESS, with one Resource (row 4, {@code
 * biobank:1:collection:1}) represented by 109. Admin is 101. Both the Negotiation and its Resource
 * are pinned to definition rows this test wrote. The Negotiation's System Event is called {@code
 * AUTO_CONCLUDE}, so a conclusion through Feedback is told apart from the old listener's {@code
 * CONCLUDE}.
 *
 * <p>Feedback runs after the commit, on the committing thread, so its effects are in place by the
 * time the Resource move returns.
 *
 * <p>The tests that move a Resource run as the admin, so the old listener, which reads the
 * Resources as the current user, would be able to conclude the Negotiation if it did not leave
 * pinned Negotiations alone.
 *
 * <p>{@code @DirtiesContext} runs after every method, for the reasons {@link
 * EventFiringIntegrationTest} gives.
 */
@IntegrationTest(loadTestData = true)
@Import(FiringTestStrategies.class)
@RecordApplicationEvents
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class FeedbackIntegrationTest {

  private static final String NEGOTIATION = "negotiation-1";
  private static final String RESOURCE = "biobank:1:collection:1";
  private static final long RESOURCE_ROW_ID = 4L;

  private static final long ADMIN = 101L;
  private static final long REPRESENTATIVE = 109L;
  private static final long SYSTEM_PERSON = 0L;

  private static final String IN_PROGRESS = "IN_PROGRESS";
  private static final String CONCLUDED = "CONCLUDED";
  private static final String AUTO_CONCLUDE = "AUTO_CONCLUDE";

  private static final String CHECKING = "CHECKING_AVAILABILITY";
  private static final String AVAILABLE = "RESOURCE_AVAILABLE";
  private static final String MADE_AVAILABLE = "RESOURCE_MADE_AVAILABLE";

  /** Leads to a terminal State. */
  private static final String MARK_AS_AVAILABLE = "MARK_AS_AVAILABLE";

  /** Leads to a State that is not terminal. */
  private static final String MARK_AS_CHECKED_AND_AVAILABLE = "MARK_AS_CHECKED_AND_AVAILABLE";

  @Autowired EventFiring firing;
  @Autowired ResourceService resourceService;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;
  @Autowired ApplicationEventPublisher publisher;
  @Autowired TransactionTemplate transactions;

  private DefinitionRows rows;

  @BeforeEach
  void setUp() {
    rows = new DefinitionRows(jdbc);
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("the last Resource reaching a terminal State concludes the Negotiation once")
  void aResourceMoveToATerminalState_concludesTheNegotiation() {
    pinEverything(writeTheNegotiationFlow());
    int recordsBefore = negotiationRecords();

    assertThat(moveTheResource(MARK_AS_AVAILABLE)).isTrue();

    assertThat(negotiationState()).isEqualTo(CONCLUDED);
    assertThat(events.stream(NegotiationStateChangeEvent.class))
        .singleElement()
        .satisfies(
            published -> {
              assertThat(published.getNegotiationId()).isEqualTo(NEGOTIATION);
              assertThat(published.getFromState()).isEqualTo(IN_PROGRESS);
              assertThat(published.getToState()).isEqualTo(CONCLUDED);
              assertThat(published.getEvent()).isEqualTo(AUTO_CONCLUDE);
            });
    assertThat(negotiationRecords()).isEqualTo(recordsBefore + 1);
    assertThat(lastNegotiationRecordAuthor())
        .as("the conclusion is the system's doing, not the representative's")
        .isEqualTo(SYSTEM_PERSON);
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a Resource move to a State that is not terminal leaves the Negotiation running")
  void aResourceMoveToARunningState_leavesTheNegotiationRunning() {
    pinEverything(writeTheNegotiationFlow());

    assertThat(moveTheResource(MARK_AS_CHECKED_AND_AVAILABLE)).isTrue();

    assertThat(negotiationState()).isEqualTo(IN_PROGRESS);
    assertThat(events.stream(NegotiationStateChangeEvent.class)).isEmpty();
  }

  /** An Override Event writes the State straight onto the link, outside the graph. */
  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("an Override to a terminal State concludes the Negotiation too")
  void anOverrideToATerminalState_concludesTheNegotiation() {
    pinEverything(writeTheNegotiationFlow());
    int recordsBefore = negotiationRecords();

    resourceService.updateResourcesInANegotiation(
        NEGOTIATION, new UpdateResourcesDTO(List.of(RESOURCE_ROW_ID), MADE_AVAILABLE));

    assertThat(negotiationState()).isEqualTo(CONCLUDED);
    assertThat(events.stream(NegotiationStateChangeEvent.class))
        .singleElement()
        .extracting(NegotiationStateChangeEvent::getEvent)
        .isEqualTo(AUTO_CONCLUDE);
    assertThat(negotiationRecords()).isEqualTo(recordsBefore + 1);
    assertThat(lastNegotiationRecordAuthor())
        .as("the conclusion is the system's doing, not the admin's")
        .isEqualTo(SYSTEM_PERSON);
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a conclusion that fails leaves the Resource's move in place")
  void aFailedConclusion_leavesTheResourceMove() {
    pinEverything(writeTheNegotiationFlow(FiringTestStrategies.FAILING_ACTION));

    assertThat(moveTheResource(MARK_AS_AVAILABLE)).isTrue();

    assertThat(resourceState()).isEqualTo(MADE_AVAILABLE);
    assertThat(negotiationState()).isEqualTo(IN_PROGRESS);
    assertThat(events.stream(NegotiationStateChangeEvent.class)).isEmpty();
  }

  /**
   * Two Resource writes commit at once and both pull the trigger. Each pull runs in its own thread,
   * so without serializing them both would read IN_PROGRESS and both would conclude.
   */
  @Test
  @DisplayName("two Resource writes committing at once conclude the Negotiation once")
  void concurrentResourceWrites_concludeOnce() throws Exception {
    pinEverything(writeTheNegotiationFlow());
    putTheResourceIn(MADE_AVAILABLE);
    int recordsBefore = negotiationRecords();
    CyclicBarrier bothReadyToCommit = new CyclicBarrier(2);
    ExecutorService threads = Executors.newFixedThreadPool(2);
    try {
      List<Future<?>> writes = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        writes.add(threads.submit(() -> publishAResourceWrite(bothReadyToCommit)));
      }
      for (Future<?> write : writes) {
        write.get(30, TimeUnit.SECONDS);
      }
    } finally {
      threads.shutdownNow();
    }

    assertThat(negotiationState()).isEqualTo(CONCLUDED);
    assertThat(negotiationRecords()).isEqualTo(recordsBefore + 1);
  }

  // ---------------------------------------------------------------- Fixtures

  private boolean moveTheResource(String event) {
    return firing
        .fire(
            LifecycleRef.resource(NEGOTIATION, RESOURCE),
            event,
            EvaluationContext.Caller.person(REPRESENTATIVE, Set.of()))
        .permitted();
  }

  /**
   * Announces a Resource State write the way every writer does, from a transaction that commits
   * only once the other thread is about to commit too.
   */
  private void publishAResourceWrite(CyclicBarrier bothReadyToCommit) {
    transactions.executeWithoutResult(
        status -> {
          publisher.publishEvent(
              new ResourceStateChangeEvent(
                  this, NEGOTIATION, RESOURCE, CHECKING, MADE_AVAILABLE, MARK_AS_AVAILABLE));
          try {
            bothReadyToCommit.await(30, TimeUnit.SECONDS);
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        });
  }

  private void putTheResourceIn(String state) {
    jdbc.update(
        "update negotiation_resource_link set current_state = ?"
            + " where negotiation_id = ? and resource_id = ?",
        state,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  private String resourceState() {
    return jdbc.queryForObject(
        "select current_state from negotiation_resource_link"
            + " where negotiation_id = ? and resource_id = ?",
        String.class,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  private String negotiationState() {
    return jdbc.queryForObject(
        "select current_state from negotiation where id = ?", String.class, NEGOTIATION);
  }

  private int negotiationRecords() {
    return jdbc.queryForObject(
        "select count(*) from negotiation_lifecycle_record where negotiation_id = ?",
        Integer.class,
        NEGOTIATION);
  }

  private Long lastNegotiationRecordAuthor() {
    return jdbc.queryForObject(
        "select created_by from negotiation_lifecycle_record where negotiation_id = ?"
            + " order by id desc limit 1",
        Long.class,
        NEGOTIATION);
  }

  /**
   * Pins the Negotiation to {@code negotiationVersion}, and its Resource, in CHECKING, to a new
   * one.
   */
  private void pinEverything(long negotiationVersion) {
    jdbc.update(
        "update negotiation set lifecycle_definition_id = ?, current_state = ? where id = ?",
        negotiationVersion,
        IN_PROGRESS,
        NEGOTIATION);
    jdbc.update(
        "update negotiation_resource_link set lifecycle_definition_id = ?, current_state = ?"
            + " where negotiation_id = ? and resource_id = ?",
        writeTheResourceFlow(),
        CHECKING,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  /**
   * IN_PROGRESS concludes through a System Event gated by {@code TERMINAL_AGGREGATION}, running
   * {@code concludingActions} in order.
   */
  private long writeTheNegotiationFlow(String... concludingActions) {
    long version = rows.writeVersion("feedback-test-negotiation", "NEGOTIATION", 1, false, false);
    long inProgress = rows.writeState(version, IN_PROGRESS, true, false);
    long concluded = rows.writeState(version, CONCLUDED, false, true);
    long concluding =
        rows.writeTransition(
            version, inProgress, rows.writeEvent(version, AUTO_CONCLUDE), concluded, "SYSTEM");
    rows.writeGuardWiring(version, concluding, "TERMINAL_AGGREGATION", 1);
    for (int i = 0; i < concludingActions.length; i++) {
      rows.writeActionWiring(concluding, concludingActions[i], "{}", i + 1);
    }
    return version;
  }

  /** CHECKING leads to a running State and to a terminal one, both for the representative. */
  private long writeTheResourceFlow() {
    long version = rows.writeVersion("feedback-test-resource", "RESOURCE", 1, false, false);
    long checking = rows.writeState(version, CHECKING, true, false);
    long available = rows.writeState(version, AVAILABLE, false, false);
    long madeAvailable = rows.writeState(version, MADE_AVAILABLE, false, true);
    rows.writeTransition(
        version,
        checking,
        rows.writeEvent(version, MARK_AS_CHECKED_AND_AVAILABLE),
        available,
        "IS_REPRESENTATIVE");
    rows.writeTransition(
        version,
        checking,
        rows.writeEvent(version, MARK_AS_AVAILABLE),
        madeAvailable,
        "IS_REPRESENTATIVE");
    return version;
  }
}
