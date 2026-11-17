package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;

import eu.bbmri_eric.negotiator.governance.resource.ResourceService;
import eu.bbmri_eric.negotiator.negotiation.NegotiationService;
import eu.bbmri_eric.negotiator.negotiation.dto.UpdateResourcesDTO;
import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationStateChangeEvent;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * A Negotiation pinned to the seeded Definition Versions concludes by itself under {@code
 * AUTO_CONCLUDE} exactly when every one of its Resources is delivered or unavailable. The two other
 * States that sound final, {@code RESOURCE_NOT_MADE_AVAILABLE} and {@code
 * RESOURCE_UNAVAILABLE_WILLING_TO_COLLECT}, leave it running.
 *
 * <p>The subject is the seeded {@code negotiation-1}, IN_PROGRESS, with a Definition Version Pin on
 * it and on its links to the seeded {@code default-negotiation} and {@code default-resource}
 * versions, the way a created and approved Negotiation carries them. Resources reach their State
 * through the Override (an admin's direct write of a State), the one path that can write each of
 * the four States directly. Feedback runs after the commit on the committing thread, so its effect
 * is in place by the time the Override returns.
 *
 * <p>{@code @DirtiesContext} runs after every method, because a concluded {@code negotiation-1} and
 * the extra link would leak into other classes.
 */
@IntegrationTest(loadTestData = true)
@RecordApplicationEvents
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class SeededAutoConclusionIntegrationTest {

  private static final String NEGOTIATION = "negotiation-1";

  /** The Resource the seed already links to {@code negotiation-1}. */
  private static final long RESOURCE_ROW_ID = 4L;

  /** A second Resource the seed does not link to {@code negotiation-1}. */
  private static final long ANOTHER_RESOURCE_ROW_ID = 5L;

  private static final long ADMIN = 101L;

  private static final String IN_PROGRESS = "IN_PROGRESS";
  private static final String CONCLUDED = "CONCLUDED";

  private static final String MADE_AVAILABLE = "RESOURCE_MADE_AVAILABLE";
  private static final String UNAVAILABLE = "RESOURCE_UNAVAILABLE";
  private static final String NOT_MADE_AVAILABLE = "RESOURCE_NOT_MADE_AVAILABLE";
  private static final String WILLING_TO_COLLECT = "RESOURCE_UNAVAILABLE_WILLING_TO_COLLECT";
  private static final String CHECKING = "CHECKING_AVAILABILITY";
  private static final String CONTACTED = "REPRESENTATIVE_CONTACTED";

  @Autowired ResourceService resourceService;
  @Autowired NegotiationService negotiationService;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;

  @BeforeEach
  void pinTheNegotiationAndItsResourcesToTheSeed() {
    jdbc.update(
        "insert into negotiation_resource_link (negotiation_id, resource_id, current_state)"
            + " values (?, ?, ?)",
        NEGOTIATION,
        ANOTHER_RESOURCE_ROW_ID,
        CONTACTED);
    jdbc.update(
        "update negotiation set lifecycle_definition_id ="
            + " (select id from lifecycle_definition where family_key = 'default-negotiation'"
            + " and version = 1)"
            + " where id = ?",
        NEGOTIATION);
    jdbc.update(
        "update negotiation_resource_link set lifecycle_definition_id ="
            + " (select id from lifecycle_definition where family_key = 'default-resource'"
            + " and version = 1)"
            + " where negotiation_id = ?",
        NEGOTIATION);
  }

  @ParameterizedTest
  @ValueSource(strings = {MADE_AVAILABLE, UNAVAILABLE})
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("every Resource delivered, or every one unavailable, concludes as AUTO_CONCLUDE")
  void everyResourceInACountingState_concludesAsAutoConclude(String state) {
    override(state, RESOURCE_ROW_ID, ANOTHER_RESOURCE_ROW_ID);

    assertThat(negotiationState()).isEqualTo(CONCLUDED);
    assertThat(conclusions())
        .containsExactly(new Conclusion(IN_PROGRESS, CONCLUDED, "AUTO_CONCLUDE"));
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a mix of delivered and unavailable Resources concludes as AUTO_CONCLUDE")
  void aMixOfDeliveredAndUnavailable_concludesAsAutoConclude() {
    override(MADE_AVAILABLE, RESOURCE_ROW_ID);
    override(UNAVAILABLE, ANOTHER_RESOURCE_ROW_ID);

    assertThat(negotiationState()).isEqualTo(CONCLUDED);
    assertThat(conclusions())
        .containsExactly(new Conclusion(IN_PROGRESS, CONCLUDED, "AUTO_CONCLUDE"));
  }

  @ParameterizedTest
  @ValueSource(strings = {NOT_MADE_AVAILABLE, WILLING_TO_COLLECT})
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("every Resource in a final-sounding State that does not count leaves it running")
  void everyResourceInAStateThatDoesNotCount_leavesTheNegotiationRunning(String state) {
    override(state, RESOURCE_ROW_ID, ANOTHER_RESOURCE_ROW_ID);

    assertThat(negotiationState()).isEqualTo(IN_PROGRESS);
    assertThat(conclusions()).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {NOT_MADE_AVAILABLE, WILLING_TO_COLLECT, CHECKING})
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName(
      "one Resource delivered and the other in a State that does not count leaves it running")
  void oneResourceNotCounting_leavesTheNegotiationRunning(String otherState) {
    override(otherState, ANOTHER_RESOURCE_ROW_ID);
    override(MADE_AVAILABLE, RESOURCE_ROW_ID);

    assertThat(negotiationState()).isEqualTo(IN_PROGRESS);
    assertThat(conclusions()).isEmpty();
  }

  private void override(String state, Long... resourceRowIds) {
    resourceService.updateResourcesInANegotiation(
        NEGOTIATION, new UpdateResourcesDTO(List.of(resourceRowIds), state));
  }

  private String negotiationState() {
    return negotiationService.findById(NEGOTIATION, false).getStatus();
  }

  private record Conclusion(String from, String to, String event) {}

  private List<Conclusion> conclusions() {
    return events.stream(NegotiationStateChangeEvent.class)
        .filter(change -> change.getNegotiationId().equals(NEGOTIATION))
        .map(
            change -> new Conclusion(change.getFromState(), change.getToState(), change.getEvent()))
        .toList();
  }
}
