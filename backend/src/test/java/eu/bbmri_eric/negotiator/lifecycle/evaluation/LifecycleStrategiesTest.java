package eu.bbmri_eric.negotiator.lifecycle.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.bbmri_eric.negotiator.lifecycle.graph.ActionContext;
import eu.bbmri_eric.negotiator.lifecycle.graph.ActionStep;
import eu.bbmri_eric.negotiator.lifecycle.graph.CompiledGraph;
import eu.bbmri_eric.negotiator.lifecycle.graph.CompiledTransition;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext.Caller;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext.SiblingResource;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext.Subject;
import eu.bbmri_eric.negotiator.lifecycle.graph.InvalidGraphException;
import eu.bbmri_eric.negotiator.lifecycle.graph.RequiredAuthority;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The four Lifecycle strategies, each tested through its own {@code check} or {@code run} rather
 * than through the evaluator. {@link TransitionEvaluatorTest} covers how they compose.
 *
 * <p>The two Guards need no test double, because they read nothing beyond the context. The parent's
 * State and the siblings' graphs are on the context, so the evaluator needs no repository.
 */
class LifecycleStrategiesTest {

  private static final long CREATOR = 101L;

  // --- NEGOTIATION_APPROVED ---------------------------------------------------------------------

  private final NegotiationApprovedGuard negotiationApproved = new NegotiationApprovedGuard();

  private static EvaluationContext resourceUnder(String parentState) {
    return EvaluationContext.forResource(
        Caller.person(CREATOR, Set.of()),
        Subject.resource("negotiation-1", "biobank:1:collection:1", "SUBMITTED", CREATOR, Set.of()),
        parentState);
  }

  @Test
  @DisplayName("parent-approval passes while the parent Negotiation is in progress")
  void negotiationApproved_whenTheParentIsInProgress_passes() {
    assertThat(negotiationApproved.check(resourceUnder("IN_PROGRESS"), NoParams.INSTANCE).passed())
        .isTrue();
  }

  /**
   * Covers every State of the Negotiation graph, so the test checks the rule and not one State. The
   * passing row stops a Guard that refuses everywhere from passing the test.
   */
  @ParameterizedTest
  @CsvSource({
    "DRAFT,false",
    "SUBMITTED,false",
    "APPROVED,false",
    "IN_PROGRESS,true",
    "PAUSED,false",
    "DECLINED,false",
    "ABANDONED,false",
    "CONCLUDED,false"
  })
  @DisplayName("parent-approval permits Resource work only while the parent is in progress")
  void negotiationApproved_permitsResourceWorkOnlyWhileTheParentIsInProgress(
      String parentState, boolean expected) {
    assertThat(negotiationApproved.check(resourceUnder(parentState), NoParams.INSTANCE).passed())
        .isEqualTo(expected);
  }

  @Test
  @DisplayName("parent-approval's refusal says what the parent State was and what it needed")
  void negotiationApproved_whenRefusing_saysWhatTheParentStateWasAndWhatItNeeded() {
    assertThat(negotiationApproved.check(resourceUnder("PAUSED"), NoParams.INSTANCE))
        .satisfies(
            verdict -> {
              assertThat(verdict.reasonCode()).isEqualTo("PARENT_NEGOTIATION_NOT_IN_PROGRESS");
              assertThat(verdict.details())
                  .containsEntry("parentNegotiationState", "PAUSED")
                  .containsEntry("requiredParentState", "IN_PROGRESS");
            });
  }

  // --- TERMINAL_AGGREGATION --------------------------------------------------------------------

  private final TerminalAggregationGuard terminalAggregation = new TerminalAggregationGuard();

  /** Two Resource definitions that disagree about which State means finished. */
  private static CompiledGraph strictFlow() {
    return CompiledGraph.builder(10L)
        .initialState("SUBMITTED")
        .terminalState("RESOURCE_MADE_AVAILABLE")
        .state("RESOURCE_NOT_MADE_AVAILABLE")
        .build();
  }

  private static CompiledGraph generousFlow() {
    return CompiledGraph.builder(20L)
        .initialState("SUBMITTED")
        .terminalState("RESOURCE_MADE_AVAILABLE")
        .terminalState("RESOURCE_NOT_MADE_AVAILABLE")
        .build();
  }

  private static EvaluationContext negotiationOver(SiblingResource... resources) {
    return EvaluationContext.forNegotiation(
        Caller.system(),
        Subject.negotiation("negotiation-1", "IN_PROGRESS", CREATOR),
        List.of(resources));
  }

  @Test
  @DisplayName("terminal aggregation passes when every Resource is in a terminal State")
  void terminalAggregation_whenEveryResourceIsInATerminalState_passes() {
    EvaluationContext context =
        negotiationOver(
            new SiblingResource.Started(1L, "RESOURCE_MADE_AVAILABLE", strictFlow()),
            new SiblingResource.Started(2L, "RESOURCE_MADE_AVAILABLE", generousFlow()));

    assertThat(terminalAggregation.check(context, NoParams.INSTANCE).passed()).isTrue();
  }

  @Test
  @DisplayName("terminal aggregation refuses while one Resource is still running, and names it")
  void terminalAggregation_whenOneResourceIsStillRunning_refusesAndNamesIt() {
    EvaluationContext context =
        negotiationOver(
            new SiblingResource.Started(1L, "RESOURCE_MADE_AVAILABLE", strictFlow()),
            new SiblingResource.Started(2L, "SUBMITTED", strictFlow()));

    assertThat(terminalAggregation.check(context, NoParams.INSTANCE))
        .satisfies(
            verdict -> {
              assertThat(verdict.passed()).isFalse();
              assertThat(verdict.reasonCode()).isEqualTo("RESOURCES_STILL_RUNNING");
              assertThat(verdict.details())
                  .containsEntry("unfinishedResourceIds", List.of(2L))
                  .containsEntry("unfinishedCount", 1)
                  .containsEntry("resourceCount", 2);
            });
  }

  /**
   * Both Resources are in the same State, but only one definition calls it terminal, so the answer
   * depends only on which version each Resource is pinned to.
   */
  @Test
  @DisplayName(
      "terminal aggregation asks each Resource's own pinned version whether it is finished")
  void terminalAggregation_asksEachResourcesOwnPinnedVersion() {
    SiblingResource underStrict =
        new SiblingResource.Started(1L, "RESOURCE_NOT_MADE_AVAILABLE", strictFlow());
    SiblingResource underGenerous =
        new SiblingResource.Started(2L, "RESOURCE_NOT_MADE_AVAILABLE", generousFlow());

    assertThat(underStrict.isFinished()).isFalse();
    assertThat(underGenerous.isFinished()).isTrue();
    assertThat(
            terminalAggregation.check(negotiationOver(underGenerous), NoParams.INSTANCE).passed())
        .isTrue();
    assertThat(terminalAggregation.check(negotiationOver(underStrict), NoParams.INSTANCE).passed())
        .isFalse();
  }

  @Test
  @DisplayName("terminal aggregation refuses while a Resource has not started, and names it")
  void terminalAggregation_whenAResourceHasNotStarted_refusesAndNamesIt() {
    EvaluationContext context =
        negotiationOver(
            new SiblingResource.Started(1L, "RESOURCE_MADE_AVAILABLE", strictFlow()),
            new SiblingResource.Unstarted(2L));

    assertThat(terminalAggregation.check(context, NoParams.INSTANCE))
        .satisfies(
            verdict -> {
              assertThat(verdict.passed()).isFalse();
              assertThat(verdict.details()).containsEntry("unfinishedResourceIds", List.of(2L));
            });
  }

  @Test
  @DisplayName("terminal aggregation passes vacuously over a Negotiation with no Resources")
  void terminalAggregation_whenTheNegotiationHasNoResources_passes() {
    assertThat(terminalAggregation.check(negotiationOver(), NoParams.INSTANCE).passed()).isTrue();
  }

  // --- SET_POST_VISIBILITY ----------------------------------------------------------------------

  private final RecordingPostVisibility posts = new RecordingPostVisibility();

  private static ActionContext committing(String event) {
    return new ActionContext(
        EvaluationContext.forNegotiation(
            Caller.person(CREATOR, Set.of()),
            Subject.negotiation("negotiation-1", "DRAFT", CREATOR),
            List.of()),
        new CompiledTransition("DRAFT", event, "SUBMITTED", Set.of(RequiredAuthority.IS_CREATOR)));
  }

  /**
   * {@code DisablePostsAction} changes both flags, which is why {@code BOTH} exists. Without it the
   * abandon Transition would need two Wiring rows.
   */
  @ParameterizedTest
  @CsvSource({
    "PUBLIC,true,'public=true'",
    "PRIVATE,true,'private=true'",
    "BOTH,false,'public=false,private=false'"
  })
  @DisplayName("post-visibility reproduces each of the three dump Actions from one Wiring row")
  void setPostVisibility_reproducesEachDumpActionFromOneWiringRow(
      String scope, boolean enabled, String expected) {
    SetPostVisibilityAction action = new SetPostVisibilityAction(posts);

    action.run(
        committing("SUBMIT"),
        new SetPostVisibilityAction.Params(SetPostVisibilityAction.Scope.valueOf(scope), enabled));

    assertThat(String.join(",", posts.calls)).isEqualTo(expected);
  }

  @Test
  @DisplayName("post-visibility reads its scope and flag out of the Wiring row's configuration")
  void setPostVisibility_readsItsScopeAndFlagOutOfTheWiringRowsJson() throws Exception {
    ActionRegistry registry =
        new ActionRegistry(new ObjectMapper(), List.of(new SetPostVisibilityAction(posts)));

    ActionStep step =
        registry.bind(SetPostVisibilityAction.TYPE_KEY, "{\"scope\":\"BOTH\",\"enabled\":false}");
    step.run(committing("ABANDON"));

    assertThat(step.typeKey()).isEqualTo("SET_POST_VISIBILITY");
    assertThat(posts.calls).containsExactly("public=false", "private=false");
  }

  /**
   * One bean serves all three Wiring rows. The {@code DefaultWebhookMappingStrategy} pattern of one
   * class configured as several beans does not fit here, because those beans each declare a
   * different key and these would all declare the same one.
   */
  @Test
  @DisplayName("post-visibility declared as three beans collides on one key and fails the boot")
  void setPostVisibility_configuredAsThreeBeans_wouldFailTheBoot() {
    ObjectMapper mapper = new ObjectMapper();
    List<Action<?>> threeBeans =
        List.of(
            new SetPostVisibilityAction(posts),
            new SetPostVisibilityAction(posts),
            new SetPostVisibilityAction(posts));

    assertThatThrownBy(() -> new ActionRegistry(mapper, threeBeans))
        .isInstanceOf(InvalidGraphException.class)
        .hasMessageContaining("SET_POST_VISIBILITY")
        .hasMessageContaining(SetPostVisibilityAction.class.getName());
  }

  // --- SPAWN_RESOURCE_LIFECYCLES ---------------------------------------------------------------

  @Test
  @DisplayName("spawn is registered, so a Wiring row can name it")
  void spawnResourceLifecycles_isRegisteredSoAWiringRowCanNameIt() {
    ActionRegistry registry =
        new ActionRegistry(new ObjectMapper(), List.of(new SpawnResourceLifecyclesAction()));

    assertThat(registry.typeKeys()).containsExactly("SPAWN_RESOURCE_LIFECYCLES");
    assertThat(registry.bind("SPAWN_RESOURCE_LIFECYCLES", null).typeKey())
        .isEqualTo("SPAWN_RESOURCE_LIFECYCLES");
  }

  /** Spawn has no body, and throwing is safer than doing nothing. */
  @Test
  @DisplayName("spawn refuses to run, because it has no body")
  void spawnResourceLifecycles_refusesToRun() {
    assertThatThrownBy(
            () -> new SpawnResourceLifecyclesAction().run(committing("APPROVE"), NoParams.INSTANCE))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("not built yet")
        .hasMessageContaining("negotiation-1");
  }

  private static final class RecordingPostVisibility implements PostVisibility {

    private final List<String> calls = new ArrayList<>();

    @Override
    public void setPublicPostsEnabled(String negotiationId, boolean enabled) {
      calls.add("public=" + enabled);
    }

    @Override
    public void setPrivatePostsEnabled(String negotiationId, boolean enabled) {
      calls.add("private=" + enabled);
    }
  }
}
