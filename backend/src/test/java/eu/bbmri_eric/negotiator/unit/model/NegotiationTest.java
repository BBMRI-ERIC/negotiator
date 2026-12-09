package eu.bbmri_eric.negotiator.unit.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.RETURNS_MOCKS;
import static org.mockito.Mockito.mock;

import eu.bbmri_eric.negotiator.governance.resource.Resource;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

public class NegotiationTest {

  private final LifecycleReferences states = mock(LifecycleReferences.class, RETURNS_MOCKS);

  @Test
  void createNegotiation_ConstructorAndBuilder_Ok() {
    Negotiation negotiation = new Negotiation();
    assertInstanceOf(Negotiation.class, negotiation);
    Negotiation negotiationFromBuilder = Negotiation.builder().build();
    assertInstanceOf(Negotiation.class, negotiationFromBuilder);
  }

  @Test
  void getNegotiationResources_Ok() {
    Negotiation negotiation = new Negotiation();
    Resource resource = new Resource();
    resource.setSourceId("fancyId");
    negotiation.setResources(new HashSet<>(List.of(resource)));
    assertEquals(Set.of(resource), negotiation.getResources());
  }

  @Test
  void equals_sameIds_equal() {
    Negotiation negotiation = new Negotiation();
    negotiation.setId("sameId");
    Negotiation negotiation2 = new Negotiation();
    negotiation2.setId("sameId");
    assertEquals(negotiation, negotiation2);
  }

  @Test
  void equals_noIds_equal() {
    assertEquals(new Negotiation(), new Negotiation());
  }

  @Test
  void setCurrentState_Ok() {
    Negotiation negotiation = Negotiation.builder().currentState("SUBMITTED").build();
    negotiation.pin(1L);
    assertEquals("SUBMITTED", negotiation.getCurrentState());
    negotiation.setCurrentState("APPROVED", states);
    assertEquals("APPROVED", negotiation.getCurrentState());
  }

  @Test
  void setCurrentState_unpinned_isRefused() {
    Negotiation negotiation = Negotiation.builder().build();
    assertThrows(IllegalStateException.class, () -> negotiation.setCurrentState("DRAFT", states));
  }

  @Test
  void setResourceState_resourceNotLinked_throwsIllegalArg() {
    Negotiation negotiation = Negotiation.builder().build();
    assertThrows(
        IllegalArgumentException.class,
        () -> negotiation.setStateForResource("collection:1", "SUBMITTED", states));
  }

  @Test
  void setResourceState_resourceLinked_ok() {
    Negotiation negotiation = Negotiation.builder().build();
    Resource resource = new Resource();
    resource.setSourceId("fancyId");
    negotiation.addResource(resource);
    negotiation.setStateForResource("fancyId", "SUBMITTED", states);
    assertEquals("SUBMITTED", negotiation.getCurrentStateForResource(("fancyId")));
  }

  @Test
  void setResourceState_unpinnedLink_isRefusedAndLeavesTheLink() {
    Negotiation negotiation = Negotiation.builder().build();
    Resource resource = new Resource();
    resource.setSourceId("fancyId");
    negotiation.addResource(resource);
    assertThrows(
        IllegalStateException.class,
        () -> negotiation.setStateForResource("fancyId", "RESOURCE_AVAILABLE", states));
    assertNull(negotiation.getCurrentStateForResource("fancyId"));
  }

  @Test
  void newNegotiationCurrentState_hasNoDefaultValue() {
    assertNull(Negotiation.builder().build().getCurrentState());
  }

  @Test
  void getLifecycleHistory_newNegotiation_isEmpty() {
    Negotiation negotiation = Negotiation.builder().build();
    assertEquals(0, negotiation.getLifecycleHistory().size());
  }

  @Test
  void setCurrentState_correctly_updatesHistory() {
    Negotiation negotiation = Negotiation.builder().build();
    negotiation.pin(1L);
    negotiation.setCurrentState("SUBMITTED", states);
    negotiation.setCurrentState("IN_PROGRESS", states);
    assertEquals(2, negotiation.getLifecycleHistory().size());
  }
}
