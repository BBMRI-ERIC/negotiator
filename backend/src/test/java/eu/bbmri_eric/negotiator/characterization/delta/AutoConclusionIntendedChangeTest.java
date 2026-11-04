package eu.bbmri_eric.negotiator.characterization.delta;

import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.NEGOTIATION;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.REPRESENTATIVE;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.RESOURCE;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.authenticateAs;
import static eu.bbmri_eric.negotiator.characterization.service.SeededResourceSubject.putResourceInState;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import eu.bbmri_eric.negotiator.characterization.adapter.LifecycleTestAdapter;
import eu.bbmri_eric.negotiator.characterization.adapter.LifecycleTestAdapterConfig;
import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationStateChangeEvent;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * A Negotiation concludes by itself under the Event {@code AUTO_CONCLUDE}, published exactly once.
 * Under Spring Statemachine it concluded under {@code CONCLUDE}.
 *
 * <p>Every Negotiation is pinned to a Definition Version: a new one at creation, an existing one by
 * the V40.7 migration, which also pinned the Resources that had started. The seeded {@code
 * negotiation-1} is such a Negotiation, with its only Resource pinned. The test lets that Resource
 * finish. Webhook subscribers see the new Event name.
 *
 * <p>{@code NegotiationConclusionTest} pins the rest of the conclusion: when it happens, the one
 * Lifecycle Record it writes, and who that Record is attributed to.
 */
@IntegrationTest(loadTestData = true)
@Import(LifecycleTestAdapterConfig.class)
@RecordApplicationEvents
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Tag(IntendedDelta.TAG)
class AutoConclusionIntendedChangeTest {

  private static final Duration SETTLE = Duration.ofSeconds(3);

  @Autowired LifecycleTestAdapter adapter;
  @Autowired JdbcTemplate jdbcTemplate;
  @Autowired ApplicationEvents events;

  @AfterEach
  void clearAuthentication() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @DisplayName("a Negotiation whose Resources finish concludes once, as AUTO_CONCLUDE")
  void negotiation_whenItsResourcesFinish_concludesAsAutoConclude() {
    putResourceInState(jdbcTemplate, "ACCESS_CONDITIONS_MET");
    authenticateAs(REPRESENTATIVE);

    adapter.sendResourceEvent(NEGOTIATION, RESOURCE, "GRANT_ACCESS_TO_RESOURCE");

    await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> "CONCLUDED".equals(adapter.currentNegotiationState(NEGOTIATION)));
    await()
        .pollInSameThread()
        .during(SETTLE)
        .atMost(SETTLE.plusSeconds(2))
        .until(() -> conclusions().size() == 1);
    assertThat(conclusions())
        .containsExactly(new Conclusion("IN_PROGRESS", "CONCLUDED", "AUTO_CONCLUDE"));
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
