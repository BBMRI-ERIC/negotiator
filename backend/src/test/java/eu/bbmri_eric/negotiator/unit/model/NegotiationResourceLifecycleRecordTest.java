package eu.bbmri_eric.negotiator.unit.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import eu.bbmri_eric.negotiator.governance.resource.Resource;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.NegotiationResourceLifecycleRecord;
import org.junit.jupiter.api.Test;

public class NegotiationResourceLifecycleRecordTest {

  @Test
  void reaching_referencesTheResourceAndTheState() {
    Resource resource = new Resource();

    NegotiationResourceLifecycleRecord record =
        NegotiationResourceLifecycleRecord.reaching(resource, 42L);
    assertSame(resource, record.getResource());
    assertEquals(42L, record.getStateId());
  }
}
