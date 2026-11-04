package eu.bbmri_eric.negotiator.characterization.delta;

import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.ADMIN;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.NEGOTIATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * A link holds a State only once it has a Definition Version Pin, so the governance Override is
 * refused where it would write a State onto a link with none. Under Spring Statemachine an admin
 * could Override the Resources of any Negotiation past {@code DRAFT}, a {@code SUBMITTED} one
 * included, and an explicit {@code "state": null} erased the State of a link.
 *
 * <p>The {@code SUBMITTED} subject is the seeded {@code negotiation-5}, whose Resources (rows 5 and
 * 7) have neither a pin nor a State. The {@code null} subject is the pinned Resource of {@code
 * negotiation-1}.
 *
 * <p>{@code @DirtiesContext} runs per method because the old behaviour, if it came back, would
 * write States and Records onto seeded rows.
 */
@IntegrationTest(loadTestData = true)
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Tag(IntendedDelta.TAG)
class OverrideNeedsAPinnedLinkIntendedChangeTest {

  private static final String RESOURCES_ENDPOINT = "/v3/negotiations/%s/resources";
  private static final String UNDER_REVIEW = "negotiation-5";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbcTemplate;

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("an Override on a SUBMITTED Negotiation is refused and writes nothing")
  void override_onASubmittedNegotiation_isRefused() throws Exception {
    patch(UNDER_REVIEW, "{\"resourceIds\":[5,7],\"state\":\"RESOURCE_AVAILABLE\"}")
        .andExpect(status().isConflict());

    assertThat(statesOf(UNDER_REVIEW, 5L, 7L)).containsOnlyNulls();
    assertThat(resourceRecordsOf(UNDER_REVIEW)).isZero();
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("an explicit null State is a bad request and leaves the Resource's State in place")
  void explicitNullState_isABadRequest() throws Exception {
    String before = statesOf(NEGOTIATION, 4L).get(0);

    patch(NEGOTIATION, "{\"resourceIds\":[4],\"state\":null}").andExpect(status().isBadRequest());

    assertThat(before).isNotNull();
    assertThat(statesOf(NEGOTIATION, 4L)).containsExactly(before);
  }

  private ResultActions patch(String negotiationId, String body) throws Exception {
    return mockMvc.perform(
        MockMvcRequestBuilders.patch(RESOURCES_ENDPOINT.formatted(negotiationId))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private List<String> statesOf(String negotiationId, Long... resourceRowIds) {
    return Arrays.stream(resourceRowIds)
        .map(
            row ->
                jdbcTemplate.queryForObject(
                    "select current_state from negotiation_resource_link"
                        + " where negotiation_id = ? and resource_id = ?",
                    String.class,
                    negotiationId,
                    row))
        .toList();
  }

  private int resourceRecordsOf(String negotiationId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "select count(*) from negotiation_resource_lifecycle_record where negotiation_id = ?",
            Integer.class,
            negotiationId);
    return count == null ? 0 : count;
  }
}
