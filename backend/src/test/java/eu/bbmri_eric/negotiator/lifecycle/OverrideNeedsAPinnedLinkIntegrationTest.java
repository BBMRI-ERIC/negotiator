package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.ResourceStateChangeEvent;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * A link holds a State only once it has a Definition Version Pin, so an admin's Override through
 * {@code PATCH /v3/negotiations/{id}/resources} needs every listed link pinned. A refused request
 * writes nothing at all: no State, no Lifecycle Record, no new link, no state change published.
 *
 * <p>The subjects are the seeded {@code negotiation-5}, SUBMITTED, with Resources (rows 5 and 7)
 * that have neither a pin nor a State, and the seeded {@code negotiation-1}, IN_PROGRESS, whose one
 * Resource (row 4) is pinned. Row 6 is linked to neither.
 *
 * <p>{@code @DirtiesContext} runs after every method because the accepted request links a Resource
 * to a seeded Negotiation.
 */
@IntegrationTest(loadTestData = true)
@RecordApplicationEvents
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class OverrideNeedsAPinnedLinkIntegrationTest {

  private static final String UNDER_REVIEW = "negotiation-5";
  private static final String RUNNING = "negotiation-1";
  private static final long ADMIN = 101L;
  private static final String AVAILABLE = "RESOURCE_AVAILABLE";

  @Autowired WebApplicationContext context;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("an Override on unpinned links is a conflict naming them, and writes nothing")
  void override_onUnpinnedLinks_isAConflictAndWritesNothing() throws Exception {
    patch(UNDER_REVIEW, "{\"resourceIds\":[5,7],\"state\":\"%s\"}".formatted(AVAILABLE))
        .andExpect(status().isConflict())
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "The state of biobank:1:collection:2, biobank:3:collection:1 cannot be set"
                        + " before the lifecycle of the resource has started. The negotiation must"
                        + " be approved first."));

    assertThat(stateOf(UNDER_REVIEW, 5L)).isNull();
    assertThat(stateOf(UNDER_REVIEW, 7L)).isNull();
    assertThat(resourceRecordsOf(UNDER_REVIEW)).isZero();
    assertThat(events.stream(ResourceStateChangeEvent.class)).isEmpty();
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("adding a Resource with a State before approval is refused and links nothing")
  void addingAResourceWithAState_beforeApproval_isRefusedAndLinksNothing() throws Exception {
    patch(UNDER_REVIEW, "{\"resourceIds\":[6],\"state\":\"%s\"}".formatted(AVAILABLE))
        .andExpect(status().isConflict());

    assertThat(linksOf(UNDER_REVIEW, 6L)).isZero();
    assertThat(events.stream(ResourceStateChangeEvent.class)).isEmpty();
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("adding a Resource with a State to a running Negotiation still sets that State")
  void addingAResourceWithAState_toARunningNegotiation_setsIt() throws Exception {
    patch(RUNNING, "{\"resourceIds\":[6],\"state\":\"%s\"}".formatted(AVAILABLE))
        .andExpect(status().isOk());

    assertThat(stateOf(RUNNING, 6L)).isEqualTo(AVAILABLE);
    assertThat(pinOf(RUNNING, 6L)).isNotNull();
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("an explicit null State is a bad request and leaves the State in place")
  void anExplicitNullState_isABadRequest() throws Exception {
    String before = stateOf(RUNNING, 4L);

    patch(RUNNING, "{\"resourceIds\":[4],\"state\":null}").andExpect(status().isBadRequest());

    assertThat(before).isNotNull();
    assertThat(stateOf(RUNNING, 4L)).isEqualTo(before);
    assertThat(events.stream(ResourceStateChangeEvent.class)).isEmpty();
  }

  private ResultActions patch(String negotiationId, String body) throws Exception {
    return mockMvc.perform(
        MockMvcRequestBuilders.patch("/v3/negotiations/%s/resources".formatted(negotiationId))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private String stateOf(String negotiationId, long resourceRowId) {
    return jdbc.queryForObject(
        "select current_state from negotiation_resource_link"
            + " where negotiation_id = ? and resource_id = ?",
        String.class,
        negotiationId,
        resourceRowId);
  }

  /** No endpoint shows a link's Definition Version Pin, so this reads the column. */
  private Long pinOf(String negotiationId, long resourceRowId) {
    return jdbc.queryForObject(
        "select lifecycle_definition_id from negotiation_resource_link"
            + " where negotiation_id = ? and resource_id = ?",
        Long.class,
        negotiationId,
        resourceRowId);
  }

  private int linksOf(String negotiationId, long resourceRowId) {
    return jdbc.queryForObject(
        "select count(*) from negotiation_resource_link"
            + " where negotiation_id = ? and resource_id = ?",
        Integer.class,
        negotiationId,
        resourceRowId);
  }

  private int resourceRecordsOf(String negotiationId) {
    return jdbc.queryForObject(
        "select count(*) from negotiation_resource_lifecycle_record where negotiation_id = ?",
        Integer.class,
        negotiationId);
  }
}
