package eu.bbmri_eric.negotiator.negotiation.state_machine.resource;

import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.common.exceptions.WrongRequestException;
import eu.bbmri_eric.negotiator.lifecycle.FiringOutcome;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions.DefinitionDescription;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions.TransitionDescription;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleEvents;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.UnstartedLifecycleException;
import eu.bbmri_eric.negotiator.negotiation.state_machine.LifecycleRefusals;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fires Events at a Resource's Lifecycle through {@link LifecycleEvents}, on behalf of the
 * signed-in person.
 *
 * <p>Every rule on a move, the Information Requirement and the parent Negotiation's State included,
 * is the Evaluation Pipeline's. A refusal is thrown as the exception {@link LifecycleRefusals}
 * gives, inside the move's transaction.
 *
 * <p>A Lifecycle this cannot find keeps the answers this service always gave: firing at a Resource
 * that is not linked, or whose Lifecycle has not started, is a not-found carrying the Negotiation's
 * id, and its Possible Events are empty. A Lifecycle that has started but is in no State is broken
 * data and fails as such.
 */
@Service
public class ResourceLifecycleServiceImpl implements ResourceLifecycleService {

  private final LifecycleEvents lifecycleEvents;
  private final LifecycleRefusals refusals;
  private final LifecycleDescriptions lifecycleDescriptions;

  public ResourceLifecycleServiceImpl(
      LifecycleEvents lifecycleEvents,
      LifecycleRefusals refusals,
      LifecycleDescriptions lifecycleDescriptions) {
    this.lifecycleEvents = lifecycleEvents;
    this.refusals = refusals;
    this.lifecycleDescriptions = lifecycleDescriptions;
  }

  @Override
  public Set<String> getPossibleEvents(String negotiationId, String resourceId)
      throws EntityNotFoundException {
    LifecycleRef lifecycle = LifecycleRef.resource(negotiationId, resourceId);
    return noneUnlessFound(() -> lifecycleEvents.possibleEvents(lifecycle));
  }

  @Override
  public Set<String> getPossibleEventsIfRequirementsMet(String negotiationId, String resourceId)
      throws EntityNotFoundException {
    LifecycleRef lifecycle = LifecycleRef.resource(negotiationId, resourceId);
    return noneUnlessFound(() -> lifecycleEvents.possibleEventsIfRequirementsMet(lifecycle));
  }

  /**
   * Empty for a Lifecycle that has not started or a Resource the Negotiation does not link. Broken
   * data is not caught: a started Lifecycle in no State is a fault, not an empty listing.
   */
  private static Set<String> noneUnlessFound(Supplier<Set<String>> listing) {
    try {
      return listing.get();
    } catch (UnstartedLifecycleException | EntityNotFoundException e) {
      return Set.of();
    }
  }

  @Override
  @Transactional
  public String sendEvent(String negotiationId, String resourceId, String event)
      throws WrongRequestException, EntityNotFoundException {
    LifecycleRef lifecycle = LifecycleRef.resource(negotiationId, resourceId);
    FiringOutcome outcome;
    try {
      outcome = lifecycleEvents.fire(lifecycle, event);
    } catch (UnstartedLifecycleException | EntityNotFoundException e) {
      throw new EntityNotFoundException(negotiationId);
    }
    return switch (outcome) {
      case FiringOutcome.Moved moved -> moved.toState();
      case FiringOutcome.Refused refused -> throw refusals.exceptionFor(lifecycle, event, refused);
    };
  }

  /**
   * The Resource Lifecycle new work runs, the active version of the Global Default Family, walked
   * from its initial State. Each Transition nests its target's own Transitions under the target's
   * name, so a State reached along several paths appears once per path. A State with no Transition
   * out appears only as a target.
   *
   * <p>The walk does not descend into a State already on the current path, so a cycle in the graph
   * ends the path at the Transition that closes it instead of recursing for ever.
   */
  @Override
  public Map<String, Object> getStateMachineDiagram() {
    DefinitionDescription definition = lifecycleDescriptions.activeResourceDefinition();
    Map<String, Object> diagram = new HashMap<>();
    walk(definition, definition.initialState(), diagram, new HashSet<>());
    return diagram;
  }

  private static void walk(
      DefinitionDescription definition,
      String state,
      Map<String, Object> into,
      Set<String> statesOnPath) {
    statesOnPath.add(state);
    Map<String, Object> transitions = new HashMap<>();
    for (TransitionDescription transition : definition.transitions()) {
      if (transition.fromState().equals(state)) {
        Map<String, Object> node = new HashMap<>();
        node.put("target", transition.toState());
        node.put("event", transition.event());
        transitions.put(transition.event(), node);
        if (!statesOnPath.contains(transition.toState())) {
          walk(definition, transition.toState(), node, statesOnPath);
        }
      }
    }
    if (!transitions.isEmpty()) {
      into.put(state, transitions);
    }
    statesOnPath.remove(state);
  }
}
