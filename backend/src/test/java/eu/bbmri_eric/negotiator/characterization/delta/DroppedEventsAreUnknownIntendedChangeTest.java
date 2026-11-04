package eu.bbmri_eric.negotiator.characterization.delta;

import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.ADMIN;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.NEGOTIATION;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.RESOURCE;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.authenticateAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import eu.bbmri_eric.negotiator.characterization.adapter.LifecycleTestAdapter;
import eu.bbmri_eric.negotiator.characterization.adapter.LifecycleTestAdapterConfig;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * {@code START} (Negotiation) and {@code RETURN_FOR_RESUBMISSION} (Resource) sat on no Transition
 * under Spring Statemachine, and the v1 Definition Versions do not declare them. The Event check
 * now reads the Definition Version, so both are unknown Events, answered like any other name
 * nothing declares: an empty 400 at the Lifecycle URL paths and {@link IllegalArgumentException} at
 * the services, with no State moved and no Record written.
 *
 * <p>Under Spring Statemachine the enums held both, so firing either was the no-transition 409
 * ("The Negotiation is Under review, and no Transition leaves that State on Start.", and the same
 * for a Resource on Return for Resubmission). {@code NegotiationHistoryRowsTest}, {@code
 * NegotiationAuthorityParityTest} and {@code ResourceTransitionParityTest} pinned that.
 *
 * <p>The subject is the seeded {@code negotiation-1}, IN_PROGRESS, and its pinned Resource {@code
 * biobank:1:collection:1}, SUBMITTED. {@code @DirtiesContext} runs per method because the old
 * behaviour, if it came back, would only refuse, but a regression could move a seeded row.
 */
@IntegrationTest(loadTestData = true)
@AutoConfigureMockMvc
@Import(LifecycleTestAdapterConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Tag(IntendedDelta.TAG)
class DroppedEventsAreUnknownIntendedChangeTest {

  private static final String NEGOTIATIONS = "/v3/negotiations";

  @Autowired MockMvc mockMvc;
  @Autowired LifecycleTestAdapter adapter;
  @Autowired JdbcTemplate jdbcTemplate;

  @AfterEach
  void clearAuthentication() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @DisplayName("firing START at a Negotiation is an unknown Event and writes nothing")
  void start_isAnUnknownNegotiationEvent() {
    authenticateAs(ADMIN);
    int recordsBefore = negotiationRecords();

    assertThatThrownBy(() -> adapter.sendNegotiationEvent(NEGOTIATION, "START"))
        .isExactlyInstanceOf(IllegalArgumentException.class);

    assertThat(adapter.currentNegotiationState(NEGOTIATION)).isEqualTo("IN_PROGRESS");
    assertThat(negotiationRecords()).isEqualTo(recordsBefore);
  }

  @Test
  @DisplayName(
      "firing RETURN_FOR_RESUBMISSION at a Resource is an unknown Event and writes nothing")
  void returnForResubmission_isAnUnknownResourceEvent() {
    authenticateAs(ADMIN);
    int recordsBefore = resourceRecords();

    assertThatThrownBy(
            () -> adapter.sendResourceEvent(NEGOTIATION, RESOURCE, "RETURN_FOR_RESUBMISSION"))
        .isExactlyInstanceOf(IllegalArgumentException.class);

    assertThat(adapter.currentResourceState(NEGOTIATION, RESOURCE)).isEqualTo("SUBMITTED");
    assertThat(resourceRecords()).isEqualTo(recordsBefore);
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("START in a Negotiation Lifecycle URL path is an empty 400")
  void start_inTheNegotiationPath_isAnEmptyBadRequest() throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.put(
                "%s/%s/lifecycle/START".formatted(NEGOTIATIONS, NEGOTIATION)))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(""));
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("RETURN_FOR_RESUBMISSION in a Resource Lifecycle URL path is an empty 400")
  void returnForResubmission_inTheResourcePath_isAnEmptyBadRequest() throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.put(
                "%s/%s/resources/%s/lifecycle/RETURN_FOR_RESUBMISSION"
                    .formatted(NEGOTIATIONS, NEGOTIATION, RESOURCE)))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(""));
  }

  private int negotiationRecords() {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM negotiation_lifecycle_record", Integer.class);
  }

  private int resourceRecords() {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM negotiation_resource_lifecycle_record", Integer.class);
  }
}
