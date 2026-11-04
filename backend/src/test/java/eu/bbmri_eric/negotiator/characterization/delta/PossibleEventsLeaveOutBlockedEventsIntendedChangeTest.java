package eu.bbmri_eric.negotiator.characterization.delta;

import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.ADMIN;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.CREATOR;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.NEGOTIATION;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.REPRESENTATIVE;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.RESOURCE;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.authenticateAs;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.putResourceInState;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.requireInformationFor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.bbmri_eric.negotiator.characterization.adapter.LifecycleTestAdapter;
import eu.bbmri_eric.negotiator.characterization.adapter.LifecycleTestAdapterConfig;
import eu.bbmri_eric.negotiator.common.exceptions.LifecycleConflictException;
import eu.bbmri_eric.negotiator.common.exceptions.LifecycleProblemType;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Possible Events of a Resource leave out an Event that an unmet Information Requirement blocks.
 *
 * <p>The intended change, now landed. Under Spring Statemachine {@code
 * ResourceLifecycleServiceImpl.getPossibleEvents} read the graph, the caller's Required Authority
 * and the parent Negotiation's State, never the Information Requirements that {@code sendEvent}
 * checked, so a Requirement changed nothing in the listing: the caller was offered the Event and
 * then refused when firing it. Now Possible Events and Event Firing share one Evaluation Pipeline,
 * so the listing is a dry run of the same gates, and the Event drops out until the form is on file.
 * This class pinned the old listing until the switch and now asserts the new one.
 *
 * <p>Only the requirement half of the change is visible here. The one Guard on a Resource's Events,
 * the parent Negotiation having to be {@code IN_PROGRESS}, already emptied the listing before
 * ({@code ResourcePossibleEventsAuthorityTest}), and the Guard that decides whether a Negotiation
 * concludes by itself sits on an Event only the system may fire, which no person is offered. At
 * Negotiation scope nothing checks an Information Requirement, so nothing differs there either.
 *
 * <p>{@code @DirtiesContext} runs per method because the Requirement lookup is global: a leftover
 * {@code information_requirement} row would block that Event for every later test in the run.
 */
@IntegrationTest(loadTestData = true)
@AutoConfigureMockMvc
@Import(LifecycleTestAdapterConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Tag(IntendedDelta.TAG)
class PossibleEventsLeaveOutBlockedEventsIntendedChangeTest {

  private static final String RESOURCE_EVENTS_ENDPOINT =
      "/v3/negotiations/%s/resources/%s/lifecycle";

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Autowired LifecycleTestAdapter adapter;
  @Autowired JdbcTemplate jdbcTemplate;
  @Autowired MockMvc mockMvc;

  @AfterEach
  void clearAuthentication() {
    SecurityContextHolder.clearContext();
  }

  /**
   * With the Requirement recorded the Event drops out of the listing and the rest of the listing
   * stays as it was, and firing it is still refused by the requirement check. Before the switch the
   * listing did not change at all, so the caller was offered a dead click.
   *
   * <p>One case per kind of Required Authority, each from a State where that caller is offered the
   * Event, so the change does not depend on who is asking.
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("callersOfferedAnEvent")
  @DisplayName("delta: an Event with an unmet Requirement leaves Possible Events")
  void possibleEvents_leaveOutAnEventItsUnmetRequirementRefuses(
      String caller, long personId, String state, String event) {
    authenticateAs(personId);
    putResourceInState(jdbcTemplate, state);
    Set<String> withoutRequirement = adapter.possibleResourceEvents(NEGOTIATION, RESOURCE);
    assertThat(withoutRequirement)
        .as("%s must be offered %s from %s, or this pins nothing", caller, event, state)
        .contains(event);

    requireInformationFor(jdbcTemplate, event);

    Set<String> expected = new HashSet<>(withoutRequirement);
    expected.remove(event);
    assertThat(adapter.possibleResourceEvents(NEGOTIATION, RESOURCE))
        .as("the Requirement reaches the listing: only the blocked Event goes")
        .containsExactlyInAnyOrderElementsOf(expected);
    assertThatThrownBy(() -> adapter.sendResourceEvent(NEGOTIATION, RESOURCE, event))
        .as("and firing it is refused by the requirement check, as before")
        .isInstanceOfSatisfying(
            LifecycleConflictException.class,
            conflict ->
                assertThat(conflict.getType()).isEqualTo(LifecycleProblemType.UNMET_REQUIREMENT));
  }

  static Stream<Arguments> callersOfferedAnEvent() {
    return Stream.of(
        Arguments.of("an admin", ADMIN, "SUBMITTED", "CONTACT"),
        Arguments.of(
            "a representative of the Resource",
            REPRESENTATIVE,
            "REPRESENTATIVE_CONTACTED",
            "MARK_AS_CHECKING_AVAILABILITY"),
        Arguments.of(
            "the Negotiation's creator",
            CREATOR,
            "ACCESS_CONDITIONS_INDICATED",
            "ACCEPT_ACCESS_CONDITIONS"));
  }

  /**
   * The REST listing leaves the blocked Event out too. Before the switch it answered {@code
   * ["CONTACT", "MARK_AS_UNREACHABLE"]}.
   */
  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName(
      "delta: the REST listing of a Resource's Possible Events leaves out the blocked Event")
  void restListing_leavesOutTheBlockedEvent() throws Exception {
    putResourceInState(jdbcTemplate, "SUBMITTED");
    requireInformationFor(jdbcTemplate, "CONTACT");

    String body =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(
                    RESOURCE_EVENTS_ENDPOINT.formatted(NEGOTIATION, RESOURCE)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(MAPPER.readValue(body, new TypeReference<List<String>>() {}))
        .containsExactly("MARK_AS_UNREACHABLE");
  }
}
