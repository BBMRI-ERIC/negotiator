package eu.bbmri_eric.negotiator.lifecycle.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import eu.bbmri_eric.negotiator.lifecycle.graph.ActionCatalogue;
import eu.bbmri_eric.negotiator.lifecycle.graph.ActionContext;
import eu.bbmri_eric.negotiator.lifecycle.graph.ActionStep;
import eu.bbmri_eric.negotiator.lifecycle.graph.CompiledGraph;
import eu.bbmri_eric.negotiator.lifecycle.graph.CompiledTransition;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import eu.bbmri_eric.negotiator.lifecycle.graph.GuardCatalogue;
import eu.bbmri_eric.negotiator.lifecycle.graph.GuardStep;
import eu.bbmri_eric.negotiator.lifecycle.graph.GuardVerdict;
import eu.bbmri_eric.negotiator.lifecycle.graph.InvalidGraphException;
import eu.bbmri_eric.negotiator.lifecycle.graph.RequiredAuthority;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Definition Compilation, with no database and no Spring. The compiler takes {@link
 * DefinitionVersionRows} instead of six repositories so that this test can build the rows in
 * memory, without persisting them or giving them row ids.
 *
 * <p>The Guard catalogue is a local fake, because the test covers the fold (which rows become which
 * chain, in which order), not what a strategy does. The fake records the keys it was asked for, so
 * the test sees the order of the effective chain without running a Guard.
 *
 * <p>The builders stay here instead of in {@link DefinitionFixtures}. The repository tests hold the
 * Required Authority and the params column fixed while varying the table under test, and this test
 * does the opposite, so a shared builder would blur each caller's subject.
 */
class DefinitionCompilerTest {

  private static final long VERSION_ID = 42L;

  /**
   * The type key of a real Action, used where a Guard is expected. No Guard strategy declares it,
   * so {@link RecordingCatalogue} refuses it. That refusal keeps the two key spaces separate.
   */
  private static final String ACTION_ONLY_KEY = "SPAWN_RESOURCE_LIFECYCLES";

  private final RecordingCatalogue catalogue = new RecordingCatalogue();
  private final RecordingActionCatalogue actionCatalogue = new RecordingActionCatalogue();
  private final DefinitionCompiler compiler = new DefinitionCompiler(catalogue, actionCatalogue);

  private final LifecycleDefinition version =
      LifecycleDefinition.builder()
          .id(VERSION_ID)
          .scope(DefinitionScope.RESOURCE)
          .familyKey("standard-resource-flow")
          .name("Standard flow")
          .version(1)
          .active(true)
          .build();

  private final State submitted =
      State.builder()
          .lifecycleDefinition(version)
          .name("SUBMITTED")
          .label("Submitted")
          .initial(true)
          .build();
  private final State available =
      State.builder()
          .lifecycleDefinition(version)
          .name("RESOURCE_MADE_AVAILABLE")
          .label("Made available")
          .terminal(true)
          .build();
  private final State legacy =
      State.builder()
          .lifecycleDefinition(version)
          .name("RETURNED_FOR_RESUBMISSION")
          .label("Returned")
          .build();

  private final Event deliver = eventNamed("DELIVER");
  private final Event override = eventNamed("OVERRIDE");

  private final Transition deliverTransition =
      transition(submitted, deliver, available, Set.of(RequiredAuthority.IS_REPRESENTATIVE));

  private Event eventNamed(String name) {
    return Event.builder().lifecycleDefinition(version).name(name).label(name).build();
  }

  private Transition transition(
      State from, Event event, State to, Set<RequiredAuthority> requiredAuthority) {
    return Transition.builder()
        .lifecycleDefinition(version)
        .fromState(from)
        .event(event)
        .toState(to)
        .requiredAuthority(requiredAuthority)
        .build();
  }

  private GuardWiring definitionWide(String typeKey, int sortOrder, String params) {
    return GuardWiring.builder()
        .lifecycleDefinition(version)
        .transition(null)
        .typeKey(typeKey)
        .params(params)
        .sortOrder(sortOrder)
        .build();
  }

  private GuardWiring onTransition(
      Transition transition, String typeKey, int sortOrder, String params) {
    return GuardWiring.builder()
        .lifecycleDefinition(version)
        .transition(transition)
        .typeKey(typeKey)
        .params(params)
        .sortOrder(sortOrder)
        .build();
  }

  private ActionWiring actionOn(
      Transition transition, String typeKey, int sortOrder, String params) {
    return ActionWiring.builder()
        .transition(transition)
        .typeKey(typeKey)
        .params(params)
        .sortOrder(sortOrder)
        .build();
  }

  private DefinitionVersionRows rows(List<Transition> transitions, List<GuardWiring> wirings) {
    return rows(transitions, wirings, List.of());
  }

  private DefinitionVersionRows rows(
      List<Transition> transitions, List<GuardWiring> wirings, List<ActionWiring> actions) {
    return new DefinitionVersionRows(
        version,
        List.of(submitted, available, legacy),
        List.of(deliver, override),
        transitions,
        wirings,
        actions);
  }

  @Test
  @DisplayName("the compiled graph takes the Definition Version's row id as its identity")
  void compile_takesTheDefinitionVersionsRowIdAsTheGraphsIdentity() {
    CompiledGraph graph = compiler.compile(rows(List.of(deliverTransition), List.of()));

    assertThat(graph.definitionVersionId()).isEqualTo(VERSION_ID);
  }

  @Test
  @DisplayName("the initial and terminal flags cross into the graph as the rows declare them")
  void compile_carriesTheStateFlagsAcrossAsTheyAreDeclared() {
    CompiledGraph graph = compiler.compile(rows(List.of(deliverTransition), List.of()));

    assertThat(graph.initialState()).isEqualTo("SUBMITTED");
    assertThat(graph.isTerminal("RESOURCE_MADE_AVAILABLE")).isTrue();
    assertThat(graph.isTerminal("SUBMITTED")).isFalse();
  }

  /** A Legacy State must survive compilation to keep old data valid. */
  @Test
  @DisplayName("a Legacy State no Transition touches survives compilation")
  void compile_keepsAStateNoTransitionTouches() {
    CompiledGraph graph = compiler.compile(rows(List.of(deliverTransition), List.of()));

    assertThat(graph.declaresState("RETURNED_FOR_RESUBMISSION")).isTrue();
    assertThat(graph.transitionsFrom("RETURNED_FOR_RESUBMISSION")).isEmpty();
  }

  @Test
  @DisplayName("an Event no Transition uses survives compilation")
  void compile_keepsAnEventNoTransitionUses() {
    CompiledGraph graph = compiler.compile(rows(List.of(deliverTransition), List.of()));

    assertThat(graph.declaresEvent("OVERRIDE")).isTrue();
    assertThat(graph.transition("SUBMITTED", "OVERRIDE")).isEmpty();
  }

  @Test
  @DisplayName("the Transition row's Required Authority lands on the compiled edge")
  void compile_carriesTheRequiredAuthorityOntoTheEdge() {
    CompiledGraph graph = compiler.compile(rows(List.of(deliverTransition), List.of()));

    assertThat(graph.transition("SUBMITTED", "DELIVER"))
        .get()
        .extracting(CompiledTransition::requiredAuthority)
        .isEqualTo(Set.of(RequiredAuthority.IS_REPRESENTATIVE));
  }

  /**
   * The CHECK on {@code transition} refuses this row too, but the compiler cannot assume where its
   * rows came from.
   */
  @Test
  @DisplayName("a row mixing SYSTEM with a person authority does not compile")
  void compile_whenARowMixesSystemWithAPersonAuthority_isRefused() {
    Transition mixed =
        transition(
            submitted,
            deliver,
            available,
            Set.of(RequiredAuthority.SYSTEM, RequiredAuthority.IS_ADMIN));

    assertThatThrownBy(() -> compiler.compile(rows(List.of(mixed), List.of())))
        .isInstanceOf(InvalidGraphException.class);
  }

  @Test
  @DisplayName("a row with an empty Required Authority set compiles to an empty set")
  void compile_whenARowRequiresNoAuthorityAtAll_keepsTheEmptySet() {
    Transition empty = transition(submitted, deliver, available, Set.of());

    CompiledGraph graph = compiler.compile(rows(List.of(empty), List.of()));

    assertThat(graph.transition("SUBMITTED", "DELIVER"))
        .get()
        .extracting(CompiledTransition::requiredAuthority)
        .isEqualTo(Set.of());
  }

  /**
   * The compiler folds the two scopes so the Transition Evaluator gets one chain and never learns
   * that Guards have two scopes.
   */
  @Test
  @DisplayName("definition-wide Guards are folded in ahead of the Transition's own")
  void compile_putsDefinitionWideGuardsAheadOfTheTransitionsOwn() {
    CompiledGraph graph =
        compiler.compile(
            rows(
                List.of(deliverTransition),
                List.of(
                    onTransition(deliverTransition, "TRANSITION_SECOND", 2, null),
                    definitionWide("DEFINITION_FIRST", 1, null),
                    onTransition(deliverTransition, "TRANSITION_FIRST", 1, null),
                    definitionWide("DEFINITION_SECOND", 2, null))));

    assertThat(chainOf(graph, "SUBMITTED", "DELIVER"))
        .containsExactly(
            "DEFINITION_FIRST", "DEFINITION_SECOND", "TRANSITION_FIRST", "TRANSITION_SECOND");
  }

  @Test
  @DisplayName("each Guard scope is ordered by its own sort order rather than by row order")
  void compile_ordersEachScopeByItsOwnSortOrderRatherThanByRowOrder() {
    CompiledGraph graph =
        compiler.compile(
            rows(
                List.of(deliverTransition),
                List.of(
                    definitionWide("THIRD", 30, null),
                    definitionWide("FIRST", 10, null),
                    definitionWide("SECOND", 20, null))));

    assertThat(chainOf(graph, "SUBMITTED", "DELIVER")).containsExactly("FIRST", "SECOND", "THIRD");
  }

  /**
   * Two partial unique indexes give the two scopes independent {@code sort_order} sequences. The
   * schema accepts the same number on both sides, and the fold must not interleave them.
   */
  @Test
  @DisplayName("the same sort order on both scopes still puts the definition-wide Guard first")
  void compile_whenBothScopesUseTheSameSortOrder_stillPutsTheDefinitionWideOneFirst() {
    CompiledGraph graph =
        compiler.compile(
            rows(
                List.of(deliverTransition),
                List.of(
                    onTransition(deliverTransition, "TRANSITION_SCOPED", 1, null),
                    definitionWide("DEFINITION_WIDE", 1, null))));

    assertThat(chainOf(graph, "SUBMITTED", "DELIVER"))
        .containsExactly("DEFINITION_WIDE", "TRANSITION_SCOPED");
  }

  /** There is no uniqueness on {@code type_key}: one definition may wire a key twice. */
  @Test
  @DisplayName("one type key wired twice at different sort orders yields two steps")
  void compile_whenOneTypeKeyIsWiredTwiceAtDifferentSortOrders_keepsBoth() {
    CompiledGraph graph =
        compiler.compile(
            rows(
                List.of(deliverTransition),
                List.of(definitionWide("TWICE", 1, null), definitionWide("TWICE", 2, null))));

    assertThat(chainOf(graph, "SUBMITTED", "DELIVER")).containsExactly("TWICE", "TWICE");
  }

  /**
   * A definition-wide Guard applies to every Transition of the version, so a Transition that a
   * later version adds gets it without anyone wiring it again.
   */
  @Test
  @DisplayName("a definition-wide Guard reaches every Transition of the version")
  void compile_appliesADefinitionWideGuardToEveryTransition() {
    Transition second = transition(submitted, override, legacy, Set.of(RequiredAuthority.IS_ADMIN));
    CompiledGraph graph =
        compiler.compile(
            rows(
                List.of(deliverTransition, second),
                List.of(definitionWide("NEGOTIATION_APPROVED", 1, null))));

    assertThat(chainOf(graph, "SUBMITTED", "DELIVER")).containsExactly("NEGOTIATION_APPROVED");
    assertThat(chainOf(graph, "SUBMITTED", "OVERRIDE")).containsExactly("NEGOTIATION_APPROVED");
  }

  @Test
  @DisplayName("a Transition-scoped Guard stays off every other Transition")
  void compile_keepsATransitionScopedGuardOffEveryOtherTransition() {
    Transition second = transition(submitted, override, legacy, Set.of(RequiredAuthority.IS_ADMIN));
    CompiledGraph graph =
        compiler.compile(
            rows(
                List.of(deliverTransition, second),
                List.of(onTransition(deliverTransition, "ONLY_HERE", 1, null))));

    assertThat(chainOf(graph, "SUBMITTED", "DELIVER")).containsExactly("ONLY_HERE");
    assertThat(chainOf(graph, "SUBMITTED", "OVERRIDE")).isEmpty();
  }

  @Test
  @DisplayName("each Wiring row's raw configuration reaches the catalogue once")
  void compile_handsEachWiringsRawParamsToTheCatalogueOnce() {
    compiler.compile(
        rows(
            List.of(deliverTransition),
            List.of(definitionWide("REQUIREMENT_MET", 1, "{\"quantifier\":\"ALL\"}"))));

    assertThat(catalogue.bound)
        .containsExactly(new Bound("REQUIREMENT_MET", "{\"quantifier\":\"ALL\"}"));
  }

  /**
   * The compiler binds the row once and shares the step across Transitions. A step holds only
   * configuration, so the same instance is safe on every edge.
   */
  @Test
  @DisplayName("a definition-wide Wiring row is bound once however many Transitions carry it")
  void compile_bindsADefinitionWideWiringOnceHoweverManyTransitionsCarryIt() {
    Transition second = transition(submitted, override, legacy, Set.of(RequiredAuthority.IS_ADMIN));

    compiler.compile(
        rows(
            List.of(deliverTransition, second),
            List.of(definitionWide("NEGOTIATION_APPROVED", 1, null))));

    assertThat(catalogue.bound).hasSize(1);
  }

  @Test
  @DisplayName("a type key the catalogue refuses fails the compile rather than the firing")
  void compile_whenTheCatalogueRefusesAKey_failsTheCompileRatherThanTheFiring() {
    assertThatThrownBy(
            () ->
                compiler.compile(
                    rows(List.of(deliverTransition), List.of(definitionWide("NO_SUCH", 1, null)))))
        .isInstanceOf(InvalidGraphException.class)
        .hasMessageContaining("NO_SUCH");
  }

  @Test
  @DisplayName("a row belonging to another Definition Version is refused")
  void compile_whenARowBelongsToAnotherDefinitionVersion_isRefused() {
    LifecycleDefinition other =
        LifecycleDefinition.builder()
            .id(99L)
            .scope(DefinitionScope.RESOURCE)
            .familyKey("other")
            .name("Other")
            .version(1)
            .build();
    State foreign =
        State.builder().lifecycleDefinition(other).name("ELSEWHERE").label("Elsewhere").build();

    DefinitionVersionRows mixed =
        new DefinitionVersionRows(
            version,
            List.of(submitted, foreign),
            List.of(deliver),
            List.of(deliverTransition),
            List.of(),
            List.of());

    assertThatThrownBy(() -> compiler.compile(mixed))
        .isInstanceOf(InvalidGraphException.class)
        .hasMessageContaining("ELSEWHERE");
  }

  // --- the Action chain -------------------------------------------------------------------------

  @Test
  @DisplayName("a Transition's Actions land on its edge in sort order")
  void compile_putsTheTransitionsActionsOnItsEdgeInSortOrder() {
    CompiledGraph graph =
        compiler.compile(
            rows(
                List.of(deliverTransition),
                List.of(),
                List.of(
                    actionOn(deliverTransition, "SECOND", 20, null),
                    actionOn(deliverTransition, "FIRST", 10, null))));

    assertThat(actionsOf(graph, "SUBMITTED", "DELIVER")).containsExactly("FIRST", "SECOND");
  }

  /** Action Wiring is transition-scoped only, so there is no definition-wide chain to fold in. */
  @Test
  @DisplayName("a Transition's Actions stay off every other Transition")
  void compile_keepsATransitionsActionsOffEveryOtherTransition() {
    Transition second = transition(submitted, override, legacy, Set.of(RequiredAuthority.IS_ADMIN));
    CompiledGraph graph =
        compiler.compile(
            rows(
                List.of(deliverTransition, second),
                List.of(),
                List.of(actionOn(deliverTransition, "SET_POST_VISIBILITY", 1, null))));

    assertThat(actionsOf(graph, "SUBMITTED", "DELIVER")).containsExactly("SET_POST_VISIBILITY");
    assertThat(actionsOf(graph, "SUBMITTED", "OVERRIDE")).isEmpty();
  }

  @Test
  @DisplayName("an Action's configuration goes to the Action catalogue and not the Guard one")
  void compile_handsAnActionsRawParamsToItsOwnCatalogue() {
    compiler.compile(
        rows(
            List.of(deliverTransition),
            List.of(),
            List.of(
                actionOn(
                    deliverTransition,
                    "SET_POST_VISIBILITY",
                    1,
                    "{\"scope\":\"BOTH\",\"enabled\":false}"))));

    assertThat(actionCatalogue.bound)
        .containsExactly(
            new Bound("SET_POST_VISIBILITY", "{\"scope\":\"BOTH\",\"enabled\":false}"));
    assertThat(catalogue.bound).isEmpty();
  }

  /**
   * The two catalogues are separate key spaces. An Action key wired where a Guard belongs is
   * refused at compile time rather than dispatched to the wrong strategy.
   *
   * <p>{@code SPAWN_RESOURCE_LIFECYCLES} is the key of a real Action, and no Guard strategy
   * declares it, so the Guard catalogue refuses it as it refuses a misspelling. The compiler asks
   * the Guard catalogue about a Guard Wiring row and never falls back to the Action catalogue.
   */
  @Test
  @DisplayName("an Action key wired where a Guard belongs is refused at compile time")
  void compile_whenAnActionKeyIsWiredAsAGuard_isRefused() {
    assertThatThrownBy(
            () ->
                compiler.compile(
                    rows(
                        List.of(deliverTransition),
                        List.of(definitionWide(ACTION_ONLY_KEY, 1, null)))))
        .isInstanceOf(InvalidGraphException.class)
        .hasMessageContaining(ACTION_ONLY_KEY)
        .hasMessageContaining("Guard");
  }

  private static List<String> actionsOf(CompiledGraph graph, String fromState, String event) {
    return graph.transition(fromState, event).orElseThrow().actions().stream()
        .map(ActionStep::typeKey)
        .toList();
  }

  private static List<String> chainOf(CompiledGraph graph, String fromState, String event) {
    return graph.transition(fromState, event).orElseThrow().guards().stream()
        .map(GuardStep::typeKey)
        .toList();
  }

  private record Bound(String typeKey, String paramsJson) {}

  /**
   * A catalogue that binds any key it declares and records what it was asked. It replaces the
   * registry so this test covers the fold, not Jackson.
   *
   * <p>It does not declare {@code NO_SUCH}, which nothing declares, or {@link #ACTION_ONLY_KEY},
   * which the Action catalogue declares. The real registry refuses both the same way, because no
   * Guard strategy claims either, so the fake does too.
   */
  private static final class RecordingCatalogue implements GuardCatalogue {

    private static final Set<String> UNDECLARED = Set.of("NO_SUCH", ACTION_ONLY_KEY);

    private final List<Bound> bound = new ArrayList<>();

    @Override
    public GuardStep bind(String typeKey, String paramsJson) {
      if (UNDECLARED.contains(typeKey)) {
        throw new InvalidGraphException(
            "No Guard strategy declares the type key '%s'.".formatted(typeKey));
      }
      bound.add(new Bound(typeKey, paramsJson));
      return new GuardStep() {
        @Override
        public String typeKey() {
          return typeKey;
        }

        @Override
        public GuardVerdict check(EvaluationContext context) {
          return GuardVerdict.pass();
        }
      };
    }
  }

  /** The Action-side twin of {@link RecordingCatalogue}, over its own key space. */
  private static final class RecordingActionCatalogue implements ActionCatalogue {

    private final List<Bound> bound = new ArrayList<>();

    @Override
    public ActionStep bind(String typeKey, String paramsJson) {
      if ("NO_SUCH".equals(typeKey)) {
        throw new InvalidGraphException("No Action strategy declares the type key 'NO_SUCH'.");
      }
      bound.add(new Bound(typeKey, paramsJson));
      return new ActionStep() {
        @Override
        public String typeKey() {
          return typeKey;
        }

        @Override
        public void run(ActionContext context) {
          throw new UnsupportedOperationException("the fake does not run");
        }
      };
    }
  }
}
