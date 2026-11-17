package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;

import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationEvent;
import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationState;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.NegotiationResourceEvent;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.NegotiationResourceState;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What the seeded v1 Definition Versions show people, against the four Lifecycle enums that show it
 * today: each State's and Event's label and description, and each State's progress order.
 *
 * <p>The API reads labels, descriptions and the Resource State ordinal from the enums until the
 * definitions replace them, so the seed must say the same thing or the switch changes what people
 * see. The rows are read as SQL, because nothing public exposes these columns yet.
 *
 * <p>Two enum Events are left out of the seed because no Transition uses them, and one seeded Event
 * has no enum. Both are listed here.
 */
@IntegrationTest
class SeedMatchesTheEnumsTest {

  private static final Set<String> EVENTS_LEFT_OUT = Set.of("START", "RETURN_FOR_RESUBMISSION");

  private static final Row AUTO_CONCLUDE =
      new Row(
          "Conclude automatically",
          "Conclude the negotiation once every resource has finished",
          null);

  @Autowired JdbcTemplate jdbc;

  /** What a State or Event row shows; {@code progressOrder} is null for an Event. */
  private record Row(String label, String description, Integer progressOrder) {}

  @Test
  @DisplayName("each Negotiation State has its enum's label, description and ordinal")
  void negotiationStates_matchTheEnum() {
    Map<String, Row> expected =
        Arrays.stream(NegotiationState.values())
            .collect(
                Collectors.toMap(
                    Enum::name,
                    state -> new Row(state.getLabel(), state.getDescription(), state.ordinal())));

    assertThat(seededStates("default-negotiation")).isEqualTo(expected);
  }

  @Test
  @DisplayName("each Resource State has its enum's label, description and ordinal")
  void resourceStates_matchTheEnum() {
    Map<String, Row> expected =
        Arrays.stream(NegotiationResourceState.values())
            .collect(
                Collectors.toMap(
                    Enum::name,
                    state -> new Row(state.getLabel(), state.getDescription(), state.ordinal())));

    assertThat(seededStates("default-resource")).isEqualTo(expected);
  }

  @Test
  @DisplayName("each Negotiation Event has its enum's label and description, plus AUTO_CONCLUDE")
  void negotiationEvents_matchTheEnum() {
    Map<String, Row> expected =
        Arrays.stream(NegotiationEvent.values())
            .filter(event -> !EVENTS_LEFT_OUT.contains(event.name()))
            .collect(
                Collectors.toMap(
                    Enum::name, event -> new Row(event.getLabel(), event.getDescription(), null)));
    expected.put("AUTO_CONCLUDE", AUTO_CONCLUDE);

    assertThat(seededEvents("default-negotiation")).isEqualTo(expected);
  }

  @Test
  @DisplayName("each Resource Event has its enum's label and description")
  void resourceEvents_matchTheEnum() {
    Map<String, Row> expected =
        Arrays.stream(NegotiationResourceEvent.values())
            .filter(event -> !EVENTS_LEFT_OUT.contains(event.name()))
            .collect(
                Collectors.toMap(
                    Enum::name, event -> new Row(event.getLabel(), event.getDescription(), null)));

    assertThat(seededEvents("default-resource")).isEqualTo(expected);
  }

  private Map<String, Row> seededStates(String familyKey) {
    return jdbc
        .query(
            """
            SELECT s.name, s.label, s.description, s.progress_order
              FROM state s JOIN lifecycle_definition d ON d.id = s.lifecycle_definition_id
             WHERE d.family_key = ? AND d.version = 1
            """,
            (row, i) ->
                Map.entry(
                    row.getString("name"),
                    new Row(
                        row.getString("label"),
                        row.getString("description"),
                        row.getObject("progress_order", Integer.class))),
            familyKey)
        .stream()
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  private Map<String, Row> seededEvents(String familyKey) {
    return jdbc
        .query(
            """
            SELECT e.name, e.label, e.description
              FROM event e JOIN lifecycle_definition d ON d.id = e.lifecycle_definition_id
             WHERE d.family_key = ? AND d.version = 1
            """,
            (row, i) ->
                Map.entry(
                    row.getString("name"),
                    new Row(row.getString("label"), row.getString("description"), null)),
            familyKey)
        .stream()
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }
}
