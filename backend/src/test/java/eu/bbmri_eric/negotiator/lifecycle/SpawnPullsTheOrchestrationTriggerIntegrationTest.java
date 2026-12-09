package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import eu.bbmri_eric.negotiator.governance.resource.ResourceService;
import eu.bbmri_eric.negotiator.negotiation.dto.UpdateResourcesDTO;
import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationLifecycleService;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

/**
 * Spawn pulls the Orchestration Trigger once its pins and States commit, so a Negotiation whose
 * Resources all finished before Spawn pinned them still concludes by itself.
 *
 * <p>A Resource that holds a State but no Definition Version Pin counts as unfinished, so Feedback
 * cannot conclude the Negotiation while such a Resource is linked. Only Spawn's pin finishes it.
 *
 * <p>The subjects are seeded Negotiations pinned to the seeded {@code default-negotiation} v1,
 * whose System Event {@code AUTO_CONCLUDE} concludes a Negotiation once every Resource is delivered
 * or unavailable. Spawn runs inside an approval, and after the commit of a link to a running
 * Negotiation; either way the conclusion is read under a bounded wait.
 *
 * <p>{@code @DirtiesContext} runs after every method, because these tests move seeded Negotiations
 * and link Resources to them.
 */
@IntegrationTest(loadTestData = true)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class SpawnPullsTheOrchestrationTriggerIntegrationTest {

  private static final long ADMIN = 101L;

  private static final String CONCLUDED = "CONCLUDED";
  private static final String IN_PROGRESS = "IN_PROGRESS";
  private static final String MADE_AVAILABLE = "RESOURCE_MADE_AVAILABLE";

  @Autowired ResourceService resourceService;
  @Autowired NegotiationLifecycleService negotiationLifecycleService;
  @Autowired JdbcTemplate jdbc;

  /**
   * {@code negotiation-1} is IN_PROGRESS, and its one Resource (row 4) is pinned and already
   * delivered. Row 5 is linked with a delivered State but no pin, as a link written before pinning
   * at link time existed. The admin then links row 6, delivered too, which pins when linked, so
   * only Spawn's pin of row 5 can finish the Negotiation.
   */
  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName(
      "a delivered but unpinned Resource of a running Negotiation concludes it once Spawn ran")
  void aDeliveredUnpinnedResourceOfARunningNegotiation_concludesItOnceSpawnHasRun() {
    String negotiation = "negotiation-1";
    jdbc.update(
        "update negotiation_resource_link set current_state = ?"
            + " where negotiation_id = ? and resource_id = 4",
        MADE_AVAILABLE,
        negotiation);
    jdbc.update(
        "insert into negotiation_resource_link (negotiation_id, resource_id, current_state)"
            + " values (?, 5, ?)",
        negotiation,
        MADE_AVAILABLE);

    override(negotiation, MADE_AVAILABLE, 6L);

    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() -> assertThat(stateOf(negotiation)).isEqualTo(CONCLUDED));
  }

  /**
   * {@code negotiation-5} is SUBMITTED, with two Resources (rows 5 and 7) that have no pin. Both
   * already hold a delivered State, as links written before an Override needed a pin did; an
   * Override cannot put them there any more. Approval runs Spawn inside the move, which pins them,
   * and the approval itself publishes no Resource state change, so only Spawn's pull of the trigger
   * can conclude the Negotiation.
   */
  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("Resources delivered before approval conclude the Negotiation once Spawn ran")
  void resourcesDeliveredBeforeApproval_concludeTheNegotiationOnceSpawnHasRun() {
    String negotiation = "negotiation-5";
    jdbc.update(
        "update negotiation_resource_link set current_state = ?"
            + " where negotiation_id = ? and resource_id in (5, 7)",
        MADE_AVAILABLE,
        negotiation);

    negotiationLifecycleService.sendEvent(negotiation, "APPROVE");

    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() -> assertThat(stateOf(negotiation)).isEqualTo(CONCLUDED));
  }

  /**
   * {@code negotiation-2} is SUBMITTED and links no Resource, so Spawn writes no pin and no State
   * when it is approved. A Spawn that wrote nothing pulls no trigger, so the Negotiation stays
   * running. The state is held for a while, because a conclusion would arrive after the commit.
   */
  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a Spawn that writes nothing leaves the approved Negotiation running")
  void aSpawnThatWritesNothing_leavesTheApprovedNegotiationRunning() {
    String negotiation = "negotiation-2";

    negotiationLifecycleService.sendEvent(negotiation, "APPROVE");

    await()
        .during(Duration.ofSeconds(3))
        .atMost(Duration.ofSeconds(5))
        .untilAsserted(() -> assertThat(stateOf(negotiation)).isEqualTo(IN_PROGRESS));
  }

  private void override(String negotiation, String state, Long... resourceRowIds) {
    resourceService.updateResourcesInANegotiation(
        negotiation, new UpdateResourcesDTO(List.of(resourceRowIds), state));
  }

  private String stateOf(String negotiation) {
    return jdbc.queryForObject(
        "select current_state from negotiation where id = ?", String.class, negotiation);
  }
}
