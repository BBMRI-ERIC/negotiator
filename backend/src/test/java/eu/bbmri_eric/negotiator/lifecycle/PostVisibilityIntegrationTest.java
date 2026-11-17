package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;

import eu.bbmri_eric.negotiator.lifecycle.firing.EventFiring;
import eu.bbmri_eric.negotiator.lifecycle.firing.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

/**
 * A Negotiation Transition wired to {@code SET_POST_VISIBILITY} turns the Negotiation's post flags
 * on or off as part of the move, fired end to end against definition rows this test wrote.
 *
 * <p>The subject is the seeded {@code negotiation-1}, IN_PROGRESS. Admin is 101. Each case starts
 * with both flags set to the opposite of what the wiring asks for, so a flag that did not move
 * shows up.
 *
 * <p>{@code @DirtiesContext} runs after every method, for the reasons {@link
 * EventFiringIntegrationTest} gives.
 */
@IntegrationTest(loadTestData = true)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class PostVisibilityIntegrationTest {

  private static final String NEGOTIATION = "negotiation-1";
  private static final long ADMIN = 101L;
  private static final String PAUSE = "PAUSE";

  @Autowired EventFiring firing;
  @Autowired JdbcTemplate jdbc;

  private DefinitionRows rows;

  @BeforeEach
  void setUp() {
    rows = new DefinitionRows(jdbc);
  }

  @ParameterizedTest(name = "scope {0}, enabled {1}: public {2}, private {3}")
  @CsvSource({
    "PUBLIC,  true,  true,  false",
    "PUBLIC,  false, false, true",
    "PRIVATE, true,  false, true",
    "PRIVATE, false, true,  false",
    "BOTH,    true,  true,  true",
    "BOTH,    false, false, false",
  })
  @DisplayName("the move sets the post flags its wiring names, and leaves the other alone")
  void fire_setsThePostFlagsTheWiringNames(
      String scope, boolean enabled, boolean publicAfter, boolean privateAfter) {
    pinTheNegotiationTo(writeAPauseThatSetsPostVisibility(scope, enabled));
    setPostFlags(!enabled, !enabled);

    boolean permitted =
        firing
            .fire(
                LifecycleRef.negotiation(NEGOTIATION),
                PAUSE,
                EvaluationContext.Caller.person(ADMIN, Set.of("ROLE_ADMIN")))
            .permitted();

    assertThat(permitted).isTrue();
    assertThat(postFlag("public_posts_enabled")).as("public posts").isEqualTo(publicAfter);
    assertThat(postFlag("private_posts_enabled")).as("private posts").isEqualTo(privateAfter);
  }

  // ---------------------------------------------------------------- Fixtures

  private long writeAPauseThatSetsPostVisibility(String scope, boolean enabled) {
    long version = rows.writeVersion("post-visibility-test", "NEGOTIATION", 1, false, false);
    long inProgress = rows.writeState(version, "IN_PROGRESS", true, false);
    long paused = rows.writeState(version, "PAUSED", false, false);
    long pause =
        rows.writeTransition(
            version, inProgress, rows.writeEvent(version, PAUSE), paused, "IS_ADMIN");
    rows.writeActionWiring(
        pause,
        "SET_POST_VISIBILITY",
        "{\"scope\":\"%s\",\"enabled\":%s}".formatted(scope, enabled),
        1);
    return version;
  }

  private void pinTheNegotiationTo(long versionId) {
    jdbc.update(
        "update negotiation set lifecycle_definition_id = ? where id = ?", versionId, NEGOTIATION);
  }

  private void setPostFlags(boolean publicPosts, boolean privatePosts) {
    jdbc.update(
        "update negotiation set public_posts_enabled = ?, private_posts_enabled = ? where id = ?",
        publicPosts,
        privatePosts,
        NEGOTIATION);
  }

  private boolean postFlag(String column) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "select " + column + " from negotiation where id = ?", Boolean.class, NEGOTIATION));
  }
}
