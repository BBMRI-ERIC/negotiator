package eu.bbmri_eric.negotiator.characterization.delta;

import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.ADMIN;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.authenticateAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import eu.bbmri_eric.negotiator.characterization.adapter.LifecycleTestAdapter;
import eu.bbmri_eric.negotiator.characterization.adapter.LifecycleTestAdapterConfig;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * A link holds a State only once it has a Definition Version Pin, so a Resource added to a {@code
 * SUBMITTED} Negotiation gets no State, as one added to a {@code DRAFT} does, and approval starts
 * it with the Resources that were submitted. Under Spring Statemachine the added link got {@code
 * SUBMITTED}; Spawn starts only the links with no State, so it skipped that Resource at approval,
 * left it at {@code SUBMITTED} and never told its representatives.
 *
 * <p>The subject is the seeded {@code negotiation-5}: {@code SUBMITTED}, with rows 5 and 7 linked
 * and neither pinned nor started. The admin adds row 4 ({@code biobank:1:collection:1}), which 103
 * and 109 represent. Only row 4 brings 103 into the Negotiation, so a notification to 103 has one
 * possible cause.
 *
 * <p>The request runs through MockMvc, which leaves the test thread unauthenticated, so approval
 * authenticates the admin again in code.
 *
 * <p>{@code @DirtiesContext} runs per method because the tests link a Resource to a seeded
 * Negotiation and approve it.
 */
@IntegrationTest(loadTestData = true)
@AutoConfigureMockMvc
@Import(LifecycleTestAdapterConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Tag(IntendedDelta.TAG)
class ResourceAddedBeforeApprovalIntendedChangeTest {

  private static final String UNDER_REVIEW = "negotiation-5";
  private static final long ADDED_ROW_ID = 4L;
  private static final String ADDED = "biobank:1:collection:1";

  /** Represents only the added Resource among the Negotiation's Resources. */
  private static final long REPRESENTATIVE_OF_ADDED = 103L;

  /** The title of the notification a representative gets when a request reaches them. */
  private static final String NEW_REQUEST_TITLE = "New Negotiation Request";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbcTemplate;
  @Autowired LifecycleTestAdapter adapter;

  @AfterEach
  void clearAuthentication() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a Resource added to a SUBMITTED Negotiation gets no State")
  void addingAResource_toASubmittedNegotiation_writesNoState() throws Exception {
    addTheResource();

    assertThat(linkedRows()).contains(ADDED_ROW_ID);
    assertThat(stateOfTheAddedLink()).isNull();
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("approval starts a Resource added before it and tells its representatives")
  void approval_startsAResourceAddedBeforeIt_andNotifiesItsRepresentatives() throws Exception {
    addTheResource();
    authenticateAs(ADMIN);

    adapter.sendNegotiationEvent(UNDER_REVIEW, "APPROVE");

    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(
            () -> {
              assertThat(adapter.currentResourceState(UNDER_REVIEW, ADDED))
                  .isEqualTo("REPRESENTATIVE_CONTACTED");
              assertThat(recipientsOfANewRequest()).contains(REPRESENTATIVE_OF_ADDED);
            });
  }

  private void addTheResource() throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.patch("/v3/negotiations/%s/resources".formatted(UNDER_REVIEW))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"resourceIds\":[%d]}".formatted(ADDED_ROW_ID)))
        .andExpect(status().isOk());
  }

  private List<Long> linkedRows() {
    return jdbcTemplate.queryForList(
        "select resource_id from negotiation_resource_link where negotiation_id = ?",
        Long.class,
        UNDER_REVIEW);
  }

  private String stateOfTheAddedLink() {
    return jdbcTemplate.queryForObject(
        "select current_state from negotiation_resource_link"
            + " where negotiation_id = ? and resource_id = ?",
        String.class,
        UNDER_REVIEW,
        ADDED_ROW_ID);
  }

  private List<Long> recipientsOfANewRequest() {
    return jdbcTemplate.queryForList(
        "select recipient_id from notification where negotiation_id = ? and title = ?",
        Long.class,
        UNDER_REVIEW,
        NEW_REQUEST_TITLE);
  }
}
