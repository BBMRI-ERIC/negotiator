package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;

import eu.bbmri_eric.negotiator.integration.api.v3.TestUtils;
import eu.bbmri_eric.negotiator.negotiation.NegotiationService;
import eu.bbmri_eric.negotiator.negotiation.dto.NegotiationDTO;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import jakarta.transaction.Transactional;
import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A Negotiation pins its Definition Version when it is created: the active version of the
 * Negotiation-scope family, which on a freshly migrated database is the seeded v1.
 *
 * <p>Each test runs in a transaction that is rolled back, so the Negotiations and definition rows
 * it writes never reach another test.
 */
@IntegrationTest(loadTestData = true)
@Transactional
class NegotiationCreationPinIntegrationTest {

  private static final long CREATOR = 109L;

  @Autowired NegotiationService negotiationService;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("a submitted Negotiation is pinned to the active Negotiation version")
  void create_pinsASubmittedNegotiationToTheActiveVersion() throws IOException {
    NegotiationDTO created =
        negotiationService.create(TestUtils.createNegotiation("request-2", false), CREATOR);

    assertThat(pinOf(created.getId())).isEqualTo(activeNegotiationVersion());
  }

  @Test
  @DisplayName("a draft is pinned too, because the pin is taken at creation")
  void create_pinsADraftToTheActiveVersion() throws IOException {
    NegotiationDTO created =
        negotiationService.create(TestUtils.createNegotiation("request-2", true), CREATOR);

    assertThat(pinOf(created.getId())).isEqualTo(activeNegotiationVersion());
  }

  @Test
  @DisplayName("when a newer Negotiation version is active, a new Negotiation pins that one")
  void create_whenANewerVersionIsActive_pinsTheNewerVersion() throws IOException {
    DefinitionRows rows = new DefinitionRows(jdbc);
    rows.retireTheSeed();
    long version2 = rows.writeVersion("default-negotiation", "NEGOTIATION", 2, true, false);
    rows.writeState(version2, "SUBMITTED", true, false);

    NegotiationDTO created =
        negotiationService.create(TestUtils.createNegotiation("request-2", false), CREATOR);

    assertThat(pinOf(created.getId())).isEqualTo(version2);
  }

  private Long pinOf(String negotiationId) {
    return jdbc.queryForObject(
        "SELECT lifecycle_definition_id FROM negotiation WHERE id = ?", Long.class, negotiationId);
  }

  private long activeNegotiationVersion() {
    return jdbc.queryForObject(
        "SELECT id FROM lifecycle_definition WHERE scope = 'NEGOTIATION' AND active", Long.class);
  }
}
