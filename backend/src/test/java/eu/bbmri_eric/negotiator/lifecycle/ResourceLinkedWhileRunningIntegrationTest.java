package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import eu.bbmri_eric.negotiator.governance.resource.ResourceService;
import eu.bbmri_eric.negotiator.negotiation.dto.UpdateResourcesDTO;
import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationStateChangeEvent;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * An admin links a Resource to a Negotiation that is already running, IN_PROGRESS or PAUSED. The
 * new link is pinned when it is linked, in the request's own transaction, before any State is
 * written onto it.
 *
 * <p>Spawn is replaced by a stub that starts nothing, so every pin and every conclusion read here
 * comes from the linking request itself, not from the background Spawn that follows it.
 *
 * <p>The subject is the seeded {@code negotiation-1}: IN_PROGRESS, pinned to the seeded {@code
 * default-negotiation} v1, with one Resource (row 4, represented by 103 and 109) pinned to the
 * seeded {@code default-resource} v1. The admin links row 6, represented by 109. A request that
 * names no State puts the new link in {@code SUBMITTED}.
 *
 * <p>{@code @DirtiesContext} runs after every method because these tests write definition rows that
 * resolution reads, move seeded Negotiations and replace Spawn.
 *
 * <p>The tests that write a Resource flow of their own first deactivate the versions the migrations
 * seed, so that flow is the one resolution returns.
 */
@IntegrationTest(loadTestData = true)
@RecordApplicationEvents
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ResourceLinkedWhileRunningIntegrationTest {

  private static final String NEGOTIATION = "negotiation-1";

  private static final long LINKED_ROW_ID = 4L;
  private static final long ADDED_ROW_ID = 6L;

  private static final long ADMIN = 101L;

  private static final String SUBMITTED = "SUBMITTED";
  private static final String CONTACTED = "REPRESENTATIVE_CONTACTED";
  private static final String CHECKING = "CHECKING_AVAILABILITY";
  private static final String UNAVAILABLE = "RESOURCE_UNAVAILABLE";

  @Autowired ResourceService resourceService;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;
  @MockBean Spawn spawn;

  private DefinitionRows rows;

  @BeforeEach
  void setUp() {
    rows = new DefinitionRows(jdbc);
    when(spawn.startResourceLifecycles(anyString()))
        .thenReturn(new Spawn.Started(Set.of(), Set.of()));
  }

  /**
   * The Resource already running keeps its pin, even to a version that is no longer active. The new
   * one pins against the version active now, so the two may differ.
   */
  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a Resource linked to a running Negotiation is pinned to the active version at once")
  void link_toARunningNegotiation_pinsTheNewResourceAtOnce() {
    rows.retireTheSeed();
    pinTheNegotiation();
    long retired = writeTheResourceFlow(1, false);
    long active = writeTheResourceFlow(2, true);
    pinTheResourceTo(LINKED_ROW_ID, retired);
    putTheResourceIn(LINKED_ROW_ID, CHECKING);

    link(ADDED_ROW_ID);

    assertThat(pinOf(ADDED_ROW_ID)).isEqualTo(active);
    assertThat(stateOf(ADDED_ROW_ID)).isEqualTo(SUBMITTED);
    assertThat(pinOf(LINKED_ROW_ID)).isEqualTo(retired);
    assertThat(stateOf(LINKED_ROW_ID)).isEqualTo(CHECKING);
  }

  /** A paused Negotiation is running too, so its new link pins when linked, not at UNPAUSE. */
  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a Resource linked to a paused Negotiation is pinned to the active version at once")
  void link_toAPausedNegotiation_pinsTheNewResourceAtOnce() {
    rows.retireTheSeed();
    pinTheNegotiation();
    long active = writeTheResourceFlow(1, true);
    jdbc.update("update negotiation set current_state = 'PAUSED' where id = ?", NEGOTIATION);

    link(ADDED_ROW_ID);

    assertThat(pinOf(ADDED_ROW_ID)).isEqualTo(active);
    assertThat(stateOf(ADDED_ROW_ID)).isEqualTo(SUBMITTED);
  }

  /**
   * Every Resource of the Negotiation is already terminal. The Override in the linking request
   * writes onto a pinned link, so Feedback after the commit sees every Resource finished.
   */
  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a terminal Resource added to a finished running Negotiation concludes it at once")
  void addingAnUnavailableResource_whenEveryResourceIsTerminal_concludesWithoutSpawn() {
    putTheResourceIn(LINKED_ROW_ID, UNAVAILABLE);

    resourceService.updateResourcesInANegotiation(
        NEGOTIATION, new UpdateResourcesDTO(List.of(ADDED_ROW_ID), UNAVAILABLE));

    assertThat(stateOfTheNegotiation()).isEqualTo("CONCLUDED");
    assertThat(
            events.stream(NegotiationStateChangeEvent.class)
                .filter(change -> change.getNegotiationId().equals(NEGOTIATION))
                .map(NegotiationStateChangeEvent::getEvent)
                .toList())
        .containsExactly("AUTO_CONCLUDE");
  }

  // ---------------------------------------------------------------- Fixtures

  private void link(long resourceRowId) {
    resourceService.updateResourcesInANegotiation(
        NEGOTIATION, new UpdateResourcesDTO(List.of(resourceRowId)));
  }

  private String stateOfTheNegotiation() {
    return jdbc.queryForObject(
        "select current_state from negotiation where id = ?", String.class, NEGOTIATION);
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

  /** Pins the Negotiation to a one-State version; nothing here fires at it. */
  private void pinTheNegotiation() {
    long version = rows.writeVersion("linked-test-negotiation", "NEGOTIATION", 1, false, false);
    rows.writeState(version, "IN_PROGRESS", true, false);
    jdbc.update(
        "update negotiation set lifecycle_definition_id = ? where id = ?", version, NEGOTIATION);
  }

  /** A version of the Global Default Family with the Well-known start States. */
  private long writeTheResourceFlow(int number, boolean active) {
    long version = rows.writeVersion("linked-test-resource", "RESOURCE", number, active, true);
    long submitted = rows.writeState(version, SUBMITTED, true, false);
    long contacted = rows.writeState(version, CONTACTED, false, false);
    rows.writeState(version, "REPRESENTATIVE_UNREACHABLE", false, false);
    rows.writeState(version, CHECKING, false, false);
    rows.writeTransition(version, submitted, rows.writeEvent(version, "CONTACT"), contacted);
    return version;
  }
}
