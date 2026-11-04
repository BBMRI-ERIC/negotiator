package eu.bbmri_eric.negotiator.characterization.dump;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.bbmri_eric.negotiator.lifecycle.definition.LifecycleDefinitions;
import eu.bbmri_eric.negotiator.lifecycle.graph.ActionStep;
import eu.bbmri_eric.negotiator.lifecycle.graph.CompiledGraph;
import eu.bbmri_eric.negotiator.lifecycle.graph.CompiledTransition;
import eu.bbmri_eric.negotiator.lifecycle.graph.GuardStep;
import eu.bbmri_eric.negotiator.lifecycle.graph.RequiredAuthority;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The seeded v1 Definition Versions, compiled the way Event Firing will see them, against the
 * frozen dump of today's two graphs in {@code src/test/resources/lifecycle/}.
 *
 * <p>The seed was transcribed by hand, so this test is what catches a copying slip. Every place the
 * seed deliberately differs from the dump is listed below as a constant, each a decision about the
 * new model:
 *
 * <ul>
 *   <li>Required Authority is a set. A Negotiation Transition the dump leaves unsecured is open to
 *       an admin or the creator, because the service checks that in code; one secured by {@code
 *       ROLE_ADMIN} is open to an admin alone. A Resource rule name maps to its one value.
 *   <li>The Negotiation version gains the System Event {@code AUTO_CONCLUDE}, from {@code
 *       IN_PROGRESS} to {@code CONCLUDED}, for the system alone and guarded by {@code
 *       TERMINAL_AGGREGATION}. Today a listener concludes the Negotiation outside the graph.
 *   <li>{@code START} and {@code RETURN_FOR_RESUBMISSION} are published today but have no
 *       Transition. The seed leaves them out. The dump already lists only Events with a Transition.
 *   <li>{@code OVERRIDE} is a Resource Event with no Transition.
 *   <li>Every Resource Transition carries the {@code NEGOTIATION_APPROVED} Guard, where the dump
 *       has none: the Resource service checks the parent's State in code today.
 *   <li>The dump's three post Actions become one configurable Action, and the Transitions that
 *       start Resource work, approval and resumption, also run Spawn. Today a listener does that.
 *   <li>Only {@code RESOURCE_MADE_AVAILABLE} and {@code RESOURCE_UNAVAILABLE} are terminal: the two
 *       States that let a Negotiation conclude by itself today. The dump records no terminality.
 * </ul>
 *
 * <p>It reads no Spring Statemachine bean, only the committed files, so it survives until the seed
 * no longer needs a witness.
 */
@IntegrationTest
class SeedMatchesTheDumpTest {

  private static final String SET_POST_VISIBILITY = "SET_POST_VISIBILITY";
  private static final String SPAWN = "SPAWN_RESOURCE_LIFECYCLES";

  /** The System Event the seed adds, as a Transition of the Negotiation version. */
  private static final Edge AUTO_CONCLUDE = new Edge("IN_PROGRESS", "AUTO_CONCLUDE", "CONCLUDED");

  /** What each of the dump's post Actions becomes: the configured Action's type key and params. */
  private static final Map<String, String> POST_ACTION_PARAMS =
      Map.of(
          "EnablePublicPostsAction", "{\"scope\": \"PUBLIC\", \"enabled\": true}",
          "EnablePrivatePostsAction", "{\"scope\": \"PRIVATE\", \"enabled\": true}",
          "DisablePostsAction", "{\"scope\": \"BOTH\", \"enabled\": false}");

  /** The two Transitions that start Resource work, and so run Spawn after their own Actions. */
  private static final Set<Edge> STARTS_RESOURCE_WORK =
      Set.of(
          new Edge("SUBMITTED", "APPROVE", "IN_PROGRESS"),
          new Edge("PAUSED", "UNPAUSE", "IN_PROGRESS"));

  private static final Map<String, RequiredAuthority> RESOURCE_RULES =
      Map.of(
          "isAdmin", RequiredAuthority.IS_ADMIN,
          "isRepresentative", RequiredAuthority.IS_REPRESENTATIVE,
          "isCreator", RequiredAuthority.IS_CREATOR);

  private static final Set<String> RESOURCE_TERMINAL_STATES =
      Set.of("RESOURCE_MADE_AVAILABLE", "RESOURCE_UNAVAILABLE");

  private static final Set<String> OMITTED_EVENTS = Set.of("START", "RETURN_FOR_RESUBMISSION");

  @Autowired LifecycleDefinitions definitions;
  @Autowired JdbcTemplate jdbc;

  private record Edge(String source, String event, String target) {
    static Edge of(CompiledTransition transition) {
      return new Edge(transition.fromState(), transition.event(), transition.toState());
    }

    static Edge of(JsonNode transition) {
      return new Edge(
          transition.get("source").asText(),
          transition.get("event").asText(),
          transition.get("target").asText());
    }
  }

  // ---------------------------------------------------------------- Negotiation

  @Test
  @DisplayName("the Negotiation seed declares the dump's States and initial State")
  void negotiationSeed_declaresTheDumpsStates() throws IOException {
    JsonNode dump = dump(LifecycleGraphArtifacts.NEGOTIATION_JSON);
    CompiledGraph seed = negotiationSeed();

    assertThat(seed.states()).isEqualTo(texts(dump.get("states")));
    assertThat(seed.initialState()).isEqualTo(dump.get("initialState").asText());
    assertThat(seed.states()).noneMatch(seed::isTerminal);
  }

  @Test
  @DisplayName("the Negotiation seed has the dump's Events and Transitions, plus AUTO_CONCLUDE")
  void negotiationSeed_hasTheDumpsTransitionsPlusAutoConclude() throws IOException {
    JsonNode dump = dump(LifecycleGraphArtifacts.NEGOTIATION_JSON);
    CompiledGraph seed = negotiationSeed();

    Set<String> expectedEvents = texts(dump.get("events"));
    expectedEvents.add(AUTO_CONCLUDE.event());
    assertThat(seed.events()).isEqualTo(expectedEvents).doesNotContainAnyElementsOf(OMITTED_EVENTS);

    Set<Edge> expectedEdges = new HashSet<>(dumpEdges(dump).keySet());
    expectedEdges.add(AUTO_CONCLUDE);
    assertThat(edgesOf(seed).keySet()).isEqualTo(expectedEdges);
  }

  @Test
  @DisplayName("an admin alone fires what ROLE_ADMIN secures, an admin or the creator the rest")
  void negotiationSeed_requiredAuthorityFollowsTheDumpsSecurityRules() throws IOException {
    Map<Edge, CompiledTransition> seed = edgesOf(negotiationSeed());

    dumpEdges(dump(LifecycleGraphArtifacts.NEGOTIATION_JSON))
        .forEach(
            (edge, transition) -> {
              Set<RequiredAuthority> expected =
                  transition.get("securityRule").isNull()
                      ? Set.of(RequiredAuthority.IS_ADMIN, RequiredAuthority.IS_CREATOR)
                      : Set.of(RequiredAuthority.IS_ADMIN);
              assertThat(seed.get(edge).requiredAuthority())
                  .as(edge.toString())
                  .isEqualTo(expected);
              assertThat(texts(transition.at("/securityRule/attributes")))
                  .as(edge.toString())
                  .isSubsetOf(Set.of("ROLE_ADMIN"));
            });
    assertThat(seed.get(AUTO_CONCLUDE).requiredAuthority())
        .isEqualTo(Set.of(RequiredAuthority.SYSTEM));
  }

  @Test
  @DisplayName("only AUTO_CONCLUDE is guarded, and only by TERMINAL_AGGREGATION")
  void negotiationSeed_guardsOnlyAutoConclude() throws IOException {
    Map<Edge, CompiledTransition> seed = edgesOf(negotiationSeed());

    dumpEdges(dump(LifecycleGraphArtifacts.NEGOTIATION_JSON))
        .keySet()
        .forEach(edge -> assertThat(guardsOf(seed.get(edge))).as(edge.toString()).isEmpty());
    assertThat(guardsOf(seed.get(AUTO_CONCLUDE))).containsExactly("TERMINAL_AGGREGATION");
  }

  /**
   * The params of {@code SET_POST_VISIBILITY} are not visible on a compiled step, so they are read
   * from the Action Wiring rows of the seeded version.
   */
  @Test
  @DisplayName("each post Action becomes SET_POST_VISIBILITY, and starting Resource work spawns")
  void negotiationSeed_actionsFollowTheDumpsPostActionsAndSpawn() throws IOException {
    CompiledGraph graph = negotiationSeed();
    Map<Edge, CompiledTransition> seed = edgesOf(graph);
    Map<Edge, List<String>> seededParams = postVisibilityParamsOf(graph.definitionVersionId());

    dumpEdges(dump(LifecycleGraphArtifacts.NEGOTIATION_JSON))
        .forEach(
            (edge, transition) -> {
              List<String> dumpActions = List.copyOf(texts(transition.get("actions")));
              List<String> expectedKeys = new ArrayList<>();
              dumpActions.forEach(action -> expectedKeys.add(SET_POST_VISIBILITY));
              if (STARTS_RESOURCE_WORK.contains(edge)) {
                expectedKeys.add(SPAWN);
              }
              assertThat(actionsOf(seed.get(edge))).as(edge.toString()).isEqualTo(expectedKeys);
              assertThat(seededParams.getOrDefault(edge, List.of()))
                  .as(edge.toString())
                  .isEqualTo(dumpActions.stream().map(POST_ACTION_PARAMS::get).toList());
            });
    assertThat(actionsOf(seed.get(AUTO_CONCLUDE))).isEmpty();
  }

  // ---------------------------------------------------------------- Resource

  @Test
  @DisplayName("the Resource seed declares the dump's States, two of them terminal")
  void resourceSeed_declaresTheDumpsStates() throws IOException {
    JsonNode dump = dump(LifecycleGraphArtifacts.RESOURCE_JSON);
    CompiledGraph seed = resourceSeed();

    assertThat(seed.states()).isEqualTo(texts(dump.get("states")));
    assertThat(seed.initialState()).isEqualTo(dump.get("initialState").asText());
    assertThat(seed.states().stream().filter(seed::isTerminal).collect(Collectors.toSet()))
        .isEqualTo(RESOURCE_TERMINAL_STATES);
  }

  @Test
  @DisplayName("the Resource seed has the dump's Events and Transitions, plus OVERRIDE")
  void resourceSeed_hasTheDumpsTransitionsPlusOverride() throws IOException {
    JsonNode dump = dump(LifecycleGraphArtifacts.RESOURCE_JSON);
    CompiledGraph seed = resourceSeed();

    Set<String> expectedEvents = texts(dump.get("events"));
    expectedEvents.add("OVERRIDE");
    assertThat(seed.events()).isEqualTo(expectedEvents).doesNotContainAnyElementsOf(OMITTED_EVENTS);
    assertThat(edgesOf(seed).keySet()).isEqualTo(dumpEdges(dump).keySet());
    assertThat(edgesOf(seed).keySet()).noneMatch(edge -> edge.event().equals("OVERRIDE"));
  }

  @Test
  @DisplayName("each Resource Transition needs the dump's one rule, and the parent in progress")
  void resourceSeed_authorityAndGuardFollowTheDump() throws IOException {
    Map<Edge, CompiledTransition> seed = edgesOf(resourceSeed());

    dumpEdges(dump(LifecycleGraphArtifacts.RESOURCE_JSON))
        .forEach(
            (edge, transition) -> {
              Set<String> rules = texts(transition.at("/securityRule/attributes"));
              assertThat(rules).as(edge.toString()).hasSize(1);
              RequiredAuthority expected = RESOURCE_RULES.get(rules.iterator().next());
              CompiledTransition seeded = seed.get(edge);
              assertThat(seeded.requiredAuthority()).as(edge.toString()).containsExactly(expected);
              assertThat(guardsOf(seeded))
                  .as(edge.toString())
                  .containsExactly("NEGOTIATION_APPROVED");
              assertThat(actionsOf(seeded)).as(edge.toString()).isEmpty();
            });
  }

  // ---------------------------------------------------------------- Fixtures

  private CompiledGraph negotiationSeed() {
    return definitions.graphFor(definitions.resolveForNegotiation());
  }

  private CompiledGraph resourceSeed() {
    return definitions.graphFor(definitions.resolveForResource());
  }

  private static JsonNode dump(String fileName) throws IOException {
    String path = "/" + LifecycleGraphArtifacts.RESOURCE_DIRECTORY + "/" + fileName;
    try (InputStream in = SeedMatchesTheDumpTest.class.getResourceAsStream(path)) {
      assertThat(in).as(path).isNotNull();
      return new ObjectMapper().readTree(in);
    }
  }

  private static Set<String> texts(JsonNode array) {
    if (array == null || array.isMissingNode() || array.isNull()) {
      return new HashSet<>();
    }
    return StreamSupport.stream(array.spliterator(), false)
        .map(JsonNode::asText)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private static Map<Edge, JsonNode> dumpEdges(JsonNode dump) {
    Map<Edge, JsonNode> edges = new HashMap<>();
    dump.get("transitions").forEach(transition -> edges.put(Edge.of(transition), transition));
    assertThat(edges).hasSize(dump.get("transitionCount").asInt());
    return edges;
  }

  private static Map<Edge, CompiledTransition> edgesOf(CompiledGraph graph) {
    return graph.states().stream()
        .flatMap(state -> graph.transitionsFrom(state).stream())
        .collect(Collectors.toMap(Edge::of, transition -> transition));
  }

  private static List<String> guardsOf(CompiledTransition transition) {
    return transition.guards().stream().map(GuardStep::typeKey).toList();
  }

  private static List<String> actionsOf(CompiledTransition transition) {
    return transition.actions().stream().map(ActionStep::typeKey).toList();
  }

  private Map<Edge, List<String>> postVisibilityParamsOf(long versionId) {
    Map<Edge, List<String>> params = new HashMap<>();
    jdbc.query(
        """
        SELECT f.name AS source, e.name AS event, t.name AS target, aw.params::text AS params
          FROM action_wiring aw
          JOIN transition tr ON tr.id = aw.transition_id
          JOIN state f ON f.id = tr.from_state_id
          JOIN state t ON t.id = tr.to_state_id
          JOIN event e ON e.id = tr.event_id
         WHERE tr.lifecycle_definition_id = ? AND aw.type_key = ?
         ORDER BY aw.sort_order
        """,
        row -> {
          params
              .computeIfAbsent(
                  new Edge(
                      row.getString("source"), row.getString("event"), row.getString("target")),
                  edge -> new ArrayList<>())
              .add(row.getString("params"));
        },
        versionId,
        SET_POST_VISIBILITY);
    return params;
  }
}
