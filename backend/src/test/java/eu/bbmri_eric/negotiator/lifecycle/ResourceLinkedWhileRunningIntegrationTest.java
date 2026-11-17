package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import eu.bbmri_eric.negotiator.governance.resource.ResourceService;
import eu.bbmri_eric.negotiator.negotiation.dto.UpdateResourcesDTO;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

/**
 * An admin links a Resource to a Negotiation that is already IN_PROGRESS. The handler that hears
 * about it runs asynchronously after the commit, so every effect is read under a bounded wait.
 *
 * <p>The subject is the seeded {@code negotiation-1}: IN_PROGRESS, with one Resource (row 4,
 * represented by 103 and 109). The admin links row 6, represented by 109. A request that names no
 * State puts the new link in {@code SUBMITTED}, so the handler finds it with a State already.
 *
 * <p>{@code @DirtiesContext} runs after every method because these tests write definition rows that
 * resolution reads, and move seeded Negotiations.
 *
 * <p>Each test first deactivates the versions the migrations seed, so the Global Default it writes
 * is the one Spawn resolves.
 */
@IntegrationTest(loadTestData = true)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ResourceLinkedWhileRunningIntegrationTest {

  private static final String NEGOTIATION = "negotiation-1";

  private static final long LINKED_ROW_ID = 4L;
  private static final long ADDED_ROW_ID = 6L;

  private static final long ADMIN = 101L;

  private static final String SUBMITTED = "SUBMITTED";
  private static final String CONTACTED = "REPRESENTATIVE_CONTACTED";
  private static final String CHECKING = "CHECKING_AVAILABILITY";

  @Autowired ResourceService resourceService;
  @Autowired JdbcTemplate jdbc;

  private DefinitionRows rows;

  @BeforeEach
  void setUp() {
    rows = new DefinitionRows(jdbc);
    rows.retireTheSeed();
  }

  /**
   * The Resource already running keeps its pin, even to a version that is no longer active. The new
   * one pins against the version active now, so the two may differ.
   */
  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a Resource linked to a running, pinned Negotiation is pinned to the active version")
  void link_toAPinnedRunningNegotiation_pinsTheNewResource() {
    pinTheNegotiation();
    long retired = writeTheResourceFlow(1, false);
    long active = writeTheResourceFlow(2, true);
    pinTheResourceTo(LINKED_ROW_ID, retired);
    putTheResourceIn(LINKED_ROW_ID, CHECKING);

    link(ADDED_ROW_ID);

    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() -> assertThat(pinOf(ADDED_ROW_ID)).isEqualTo(active));
    assertThat(stateOf(ADDED_ROW_ID)).isEqualTo(SUBMITTED);
    assertThat(pinOf(LINKED_ROW_ID)).isEqualTo(retired);
    assertThat(stateOf(LINKED_ROW_ID)).isEqualTo(CHECKING);
  }

  /**
   * A Negotiation with no pin of its own predates pinning, so its Resources are started as they
   * were before pins existed: with a State and no pin.
   */
  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a Resource linked to a running, unpinned Negotiation is started without a pin")
  void link_toAnUnpinnedRunningNegotiation_startsWithoutAPin() {
    writeTheResourceFlow(1, true);
    putTheResourceIn(LINKED_ROW_ID, null);

    link(ADDED_ROW_ID);

    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() -> assertThat(stateOf(LINKED_ROW_ID)).isEqualTo(CONTACTED));
    assertThat(pinOf(LINKED_ROW_ID)).isNull();
    assertThat(pinOf(ADDED_ROW_ID)).isNull();
  }

  // ---------------------------------------------------------------- Fixtures

  private void link(long resourceRowId) {
    resourceService.updateResourcesInANegotiation(
        NEGOTIATION, new UpdateResourcesDTO(List.of(resourceRowId)));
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
