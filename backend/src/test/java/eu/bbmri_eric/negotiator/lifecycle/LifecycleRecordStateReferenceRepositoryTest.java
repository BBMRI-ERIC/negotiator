package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import eu.bbmri_eric.negotiator.config.MockUserDetailsService;
import eu.bbmri_eric.negotiator.util.RepositoryTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The migrated schema: a Lifecycle Record references the State it reached by row id, and nothing in
 * the schema limits a State name to the ones the old enums declared.
 *
 * <p>Written with SQL, because these are the database's rules and the migrations and seeds write
 * these tables with SQL too.
 */
@RepositoryTest(loadTestData = true)
@Import(MockUserDetailsService.class)
class LifecycleRecordStateReferenceRepositoryTest {

  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("a Negotiation's Lifecycle Record without a State is refused")
  void negotiationRecord_withoutAState_isRefused() {
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO negotiation_lifecycle_record (negotiation_id)"
                        + " VALUES ('negotiation-1')"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("a Resource's Lifecycle Record without a State is refused")
  void resourceRecord_withoutAState_isRefused() {
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO negotiation_resource_lifecycle_record (negotiation_id, resource_id)"
                        + " VALUES ('negotiation-1', 4)"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("a Lifecycle Record naming no existing State is refused")
  void record_referencingAnUnknownState_isRefused() {
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO negotiation_resource_lifecycle_record"
                        + " (negotiation_id, resource_id, state_id) VALUES ('negotiation-1', 4, -1)"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_negotiation_resource_lifecycle_record_state");
  }

  /**
   * History must keep resolving, so a State that history names cannot be deleted. The Legacy State
   * {@code APPROVED} has no Transition, so only the Record holds it.
   */
  @Test
  @DisplayName("a State a Lifecycle Record references cannot be deleted")
  void deleting_aStateARecordReferences_isRefused() {
    long approved =
        jdbc.queryForObject(
            "SELECT s.id FROM state s JOIN lifecycle_definition d ON d.id = s.lifecycle_definition_id"
                + " WHERE d.family_key = 'default-negotiation' AND s.name = 'APPROVED'",
            Long.class);
    jdbc.update(
        "INSERT INTO negotiation_lifecycle_record (negotiation_id, state_id)"
            + " VALUES ('negotiation-1', ?)",
        approved);

    assertThatThrownBy(() -> jdbc.update("DELETE FROM state WHERE id = ?", approved))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_negotiation_lifecycle_record_state");
  }

  @Test
  @DisplayName("neither Record table keeps a State name column")
  void recordTables_keepNoStateName() {
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.columns WHERE column_name = 'changed_to'",
                Integer.class))
        .isZero();
  }

  /**
   * A Definition Version can declare State names no enum ever had, so the current State column
   * accepts any name. It is resolved through the pin, not checked by the schema.
   */
  @Test
  @DisplayName("a Negotiation's State is not limited to the names the old enums declared")
  void negotiationState_isNotLimitedToTheOldNames() {
    jdbc.update("UPDATE negotiation SET current_state = 'ON_HOLD' WHERE id = 'negotiation-1'");

    assertThat(
            jdbc.queryForObject(
                "SELECT current_state FROM negotiation WHERE id = 'negotiation-1'", String.class))
        .isEqualTo("ON_HOLD");
  }
}
