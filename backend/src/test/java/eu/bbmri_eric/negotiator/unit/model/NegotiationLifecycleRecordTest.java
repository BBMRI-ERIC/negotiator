package eu.bbmri_eric.negotiator.unit.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationLifecycleRecord;
import org.junit.jupiter.api.Test;

public class NegotiationLifecycleRecordTest {
  @Test
  void reaching_referencesTheState() {
    NegotiationLifecycleRecord record = NegotiationLifecycleRecord.reaching(42L);
    assertEquals(42L, record.getStateId());
  }
}
