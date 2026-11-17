package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.bbmri_eric.negotiator.negotiation.dto.UpdateResourcesDTO;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * An admin's Override writes a State onto a Resource of a Negotiation still under review, a link
 * with no Definition Version Pin. Its Lifecycle Record names that State in the Definition Version
 * active now, and the link stays unpinned.
 *
 * <p>The subject is the seeded {@code negotiation-5}: SUBMITTED, with Resource row 5 linked, no
 * State and no pin. Each test retires the seeded versions and makes its own Resource version the
 * active Global Default, so the timeline's label shows which version the Record resolved in.
 *
 * <p>{@code @DirtiesContext} runs after every method because these tests write definition rows that
 * resolution reads, and Records that reference them.
 */
@IntegrationTest(loadTestData = true)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class OverrideRecordOnUnstartedLifecycleIntegrationTest {

  private static final String NEGOTIATION = "negotiation-5";
  private static final long RESOURCE_ROW_ID = 5L;
  private static final long ADMIN = 101L;

  @Autowired WebApplicationContext context;
  @Autowired JdbcTemplate jdbc;

  private MockMvc mockMvc;
  private DefinitionRows rows;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    rows = new DefinitionRows(jdbc);
    rows.retireTheSeed();
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("an Override on an unpinned link records the active version's State, unpinned")
  void override_onAnUnpinnedLink_recordsTheStateOfTheActiveVersion() throws Exception {
    long active = rows.writeVersion("override-test-resource", "RESOURCE", 1, true, true);
    rows.writeState(active, "SUBMITTED", true, false);
    long available = rows.writeState(active, "RESOURCE_AVAILABLE", false, false);
    jdbc.update(
        "UPDATE state SET label = 'Available, as the active version says' WHERE id = ?", available);

    override("RESOURCE_AVAILABLE").andExpect(status().isOk());

    mockMvc
        .perform(MockMvcRequestBuilders.get("/v3/negotiations/%s/timeline".formatted(NEGOTIATION)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$._embedded.timelineEvents.length()").value(1))
        .andExpect(
            jsonPath("$._embedded.timelineEvents[0].text")
                .value(
                    "admin changed the status of biobank:1:collection:2 to Available, as the"
                        + " active version says"));
    assertThat(pinOfTheLink()).isNull();
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("an Override naming a State the active version lacks is a server error")
  void override_toAStateTheActiveVersionLacks_isAServerError() throws Exception {
    long active = rows.writeVersion("override-test-resource", "RESOURCE", 1, true, true);
    rows.writeState(active, "SUBMITTED", true, false);

    override("RESOURCE_AVAILABLE").andExpect(status().isInternalServerError());

    mockMvc
        .perform(MockMvcRequestBuilders.get("/v3/negotiations/%s/resources".formatted(NEGOTIATION)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$._embedded.resources[?(@.id == %d)]", RESOURCE_ROW_ID).isNotEmpty())
        .andExpect(
            jsonPath("$._embedded.resources[?(@.id == %d)].currentState", RESOURCE_ROW_ID)
                .doesNotExist());
    assertThat(pinOfTheLink()).isNull();
  }

  private ResultActions override(String state) throws Exception {
    return mockMvc.perform(
        MockMvcRequestBuilders.patch("/v3/negotiations/%s/resources".formatted(NEGOTIATION))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                new ObjectMapper()
                    .writeValueAsString(new UpdateResourcesDTO(List.of(RESOURCE_ROW_ID), state))));
  }

  /** No endpoint shows a link's Definition Version Pin, so this reads the column. */
  private Long pinOfTheLink() {
    return jdbc.queryForObject(
        "select lifecycle_definition_id from negotiation_resource_link"
            + " where negotiation_id = ? and resource_id = ?",
        Long.class,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }
}
