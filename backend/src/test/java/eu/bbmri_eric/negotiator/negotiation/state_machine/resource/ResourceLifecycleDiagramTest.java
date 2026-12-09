package eu.bbmri_eric.negotiator.negotiation.state_machine.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions.DefinitionDescription;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions.TransitionDescription;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleEvents;
import eu.bbmri_eric.negotiator.negotiation.state_machine.LifecycleRefusals;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The diagram walks the active Resource version from its initial State. The seeded graph has no
 * cycle, so tests over it cannot show what a cycle does; these graphs can.
 */
class ResourceLifecycleDiagramTest {

  private final LifecycleDescriptions descriptions = mock(LifecycleDescriptions.class);
  private final ResourceLifecycleServiceImpl service =
      new ResourceLifecycleServiceImpl(
          mock(LifecycleEvents.class), mock(LifecycleRefusals.class), descriptions);

  @Test
  @DisplayName("a Transition back to a State on the path ends there instead of recursing")
  void aCycle_endsAtTheTransitionThatClosesIt() {
    when(descriptions.activeResourceDefinition())
        .thenReturn(
            definition(
                "A",
                new TransitionDescription("A", "GO", "B"),
                new TransitionDescription("B", "BACK", "A")));

    assertThat(service.getStateMachineDiagram())
        .isEqualTo(
            Map.of(
                "A",
                Map.of(
                    "GO",
                    Map.of(
                        "target",
                        "B",
                        "event",
                        "GO",
                        "B",
                        Map.of("BACK", Map.of("target", "A", "event", "BACK"))))));
  }

  @Test
  @DisplayName("a State reached along two paths is drawn under both")
  void aStateReachedTwice_isDrawnOncePerPath() {
    when(descriptions.activeResourceDefinition())
        .thenReturn(
            definition(
                "A",
                new TransitionDescription("A", "LEFT", "B"),
                new TransitionDescription("A", "RIGHT", "C"),
                new TransitionDescription("B", "ON", "C"),
                new TransitionDescription("C", "END", "D")));

    Map<String, Object> cSubtree = Map.of("END", Map.of("target", "D", "event", "END"));
    assertThat(service.getStateMachineDiagram())
        .isEqualTo(
            Map.of(
                "A",
                Map.of(
                    "LEFT",
                    Map.of(
                        "target",
                        "B",
                        "event",
                        "LEFT",
                        "B",
                        Map.of("ON", Map.of("target", "C", "event", "ON", "C", cSubtree))),
                    "RIGHT",
                    Map.of("target", "C", "event", "RIGHT", "C", cSubtree))));
  }

  private static DefinitionDescription definition(
      String initialState, TransitionDescription... transitions) {
    return new DefinitionDescription(initialState, List.of(), List.of(transitions));
  }
}
