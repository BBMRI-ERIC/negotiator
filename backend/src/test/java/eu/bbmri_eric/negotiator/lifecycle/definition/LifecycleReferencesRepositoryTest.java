package eu.bbmri_eric.negotiator.lifecycle.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences.NamedState;
import eu.bbmri_eric.negotiator.util.RepositoryTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@link LifecycleReferences} over the seeded v1 Definition Versions. The expected ids come from
 * SQL over the seed, not from the code under test.
 */
@RepositoryTest
class LifecycleReferencesRepositoryTest {

  @Autowired LifecycleDefinitionRepository definitionRepository;
  @Autowired StateRepository stateRepository;
  @Autowired JdbcTemplate jdbc;

  private LifecycleReferences references;

  @BeforeEach
  void setUp() {
    references =
        new LifecycleReferencesImpl(
            new DefinitionResolverImpl(definitionRepository), stateRepository);
  }

  @Test
  @DisplayName("a new Negotiation pins the active version of default-negotiation")
  void pinForNewNegotiation_isTheActiveNegotiationVersion() {
    assertThat(references.pinForNewNegotiation()).isEqualTo(activeVersionOf("default-negotiation"));
  }

  @Test
  @DisplayName("a new Resource link pins the active version of the Global Default Family")
  void pinForNewResourceLink_isTheActiveGlobalDefaultVersion() {
    assertThat(references.pinForNewResourceLink()).isEqualTo(activeVersionOf("default-resource"));
  }

  @Test
  @DisplayName("a State is found by name in one Definition Version, and reads back by its id")
  void stateId_findsTheNamedStateInTheVersion() {
    long version = activeVersionOf("default-negotiation");

    long id = references.stateId(version, "IN_PROGRESS");

    assertThat(id).isEqualTo(stateIdIn("default-negotiation", "IN_PROGRESS"));
    assertThat(references.state(id)).isEqualTo(new NamedState("IN_PROGRESS", "In Progress"));
  }

  @Test
  @DisplayName("a State is found by name in the active Resource version")
  void stateIdInActiveResourceVersion_findsTheNamedState() {
    long id = references.stateIdInActiveResourceVersion("RESOURCE_AVAILABLE");

    assertThat(id).isEqualTo(stateIdIn("default-resource", "RESOURCE_AVAILABLE"));
    assertThat(references.state(id))
        .isEqualTo(new NamedState("RESOURCE_AVAILABLE", "Resource Available"));
  }

  @Test
  @DisplayName("a State name the version does not declare is a broken configuration")
  void stateId_forAnUndeclaredName_throws() {
    long version = activeVersionOf("default-negotiation");

    assertThatThrownBy(() -> references.stateId(version, "RESOURCE_AVAILABLE"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("RESOURCE_AVAILABLE");
  }

  @Test
  @DisplayName("an id no State has is a broken reference")
  void state_forAnUnknownId_throws() {
    assertThatThrownBy(() -> references.state(-1L)).isInstanceOf(IllegalStateException.class);
  }

  private long activeVersionOf(String familyKey) {
    return jdbc.queryForObject(
        "SELECT id FROM lifecycle_definition WHERE family_key = ? AND active",
        Long.class,
        familyKey);
  }

  private long stateIdIn(String familyKey, String name) {
    return jdbc.queryForObject(
        "SELECT s.id FROM state s JOIN lifecycle_definition d ON d.id = s.lifecycle_definition_id"
            + " WHERE d.family_key = ? AND d.active AND s.name = ?",
        Long.class,
        familyKey,
        name);
  }
}
