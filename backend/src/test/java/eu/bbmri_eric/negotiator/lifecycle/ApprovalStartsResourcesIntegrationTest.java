package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;

import eu.bbmri_eric.negotiator.governance.resource.ResourceService;
import eu.bbmri_eric.negotiator.negotiation.dto.UpdateResourcesDTO;
import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationLifecycleService;
import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationStateChangeEvent;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * Approving a Negotiation starts its Resource Lifecycles as part of the move: Spawn runs inside the
 * approval, so every link is pinned and holds a State by the time the approval returns, with no
 * background work left to wait for.
 *
 * <p>So an Override straight after the approval finds pinned links, and once the last Resource is
 * delivered the Negotiation concludes by itself under {@code AUTO_CONCLUDE}.
 *
 * <p>The subject is the seeded {@code negotiation-5}, SUBMITTED, with two Resources (rows 5 and 7)
 * whose links carry no pin and no State. Nothing here waits: every assertion reads the rows right
 * after the call that wrote them returned.
 *
 * <p>{@code @DirtiesContext} runs after every method, because these tests move a seeded
 * Negotiation.
 */
@IntegrationTest(loadTestData = true)
@RecordApplicationEvents
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ApprovalStartsResourcesIntegrationTest {

  private static final String NEGOTIATION = "negotiation-5";
  private static final long ADMIN = 101L;
  private static final String MADE_AVAILABLE = "RESOURCE_MADE_AVAILABLE";

  @Autowired NegotiationLifecycleService negotiationLifecycleService;
  @Autowired ResourceService resourceService;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("approval has pinned and started every link by the time it returns")
  void approval_pinsAndStartsEveryLinkBeforeItReturns() {
    negotiationLifecycleService.sendEvent(NEGOTIATION, "APPROVE");

    List<Map<String, Object>> links =
        jdbc.queryForList(
            "select lifecycle_definition_id, current_state from negotiation_resource_link"
                + " where negotiation_id = ?",
            NEGOTIATION);
    assertThat(links).hasSize(2);
    assertThat(links)
        .allSatisfy(
            link -> {
              assertThat(link.get("lifecycle_definition_id")).isNotNull();
              assertThat(link.get("current_state")).isNotNull();
            });
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName(
      "an Override straight after approval, then the last Resource delivered, concludes as"
          + " AUTO_CONCLUDE")
  void anOverrideStraightAfterApproval_thenTheLastResourceDelivered_concludesAsAutoConclude() {
    negotiationLifecycleService.sendEvent(NEGOTIATION, "APPROVE");

    override(MADE_AVAILABLE, 5L);
    assertThat(negotiationState()).isEqualTo("IN_PROGRESS");

    override(MADE_AVAILABLE, 7L);
    assertThat(negotiationState()).isEqualTo("CONCLUDED");
    assertThat(
            events.stream(NegotiationStateChangeEvent.class)
                .filter(change -> change.getNegotiationId().equals(NEGOTIATION))
                .map(NegotiationStateChangeEvent::getEvent))
        .containsExactly("APPROVE", "AUTO_CONCLUDE");
  }

  private void override(String state, Long... resourceRowIds) {
    resourceService.updateResourcesInANegotiation(
        NEGOTIATION, new UpdateResourcesDTO(List.of(resourceRowIds), state));
  }

  private String negotiationState() {
    return jdbc.queryForObject(
        "select current_state from negotiation where id = ?", String.class, NEGOTIATION);
  }
}
