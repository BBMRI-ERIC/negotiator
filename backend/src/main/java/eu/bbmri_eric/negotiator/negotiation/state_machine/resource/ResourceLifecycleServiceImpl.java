package eu.bbmri_eric.negotiator.negotiation.state_machine.resource;

import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.common.exceptions.WrongRequestException;
import eu.bbmri_eric.negotiator.lifecycle.FiringOutcome;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleEvents;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.UnstartedLifecycleException;
import eu.bbmri_eric.negotiator.negotiation.state_machine.LifecycleRefusals;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.statemachine.StateMachine;
import org.springframework.statemachine.state.State;
import org.springframework.statemachine.transition.Transition;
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
 *
 * <p>{@link #getStateMachineDiagram} still reads the Spring Statemachine configuration.
 */
@Service
public class ResourceLifecycleServiceImpl implements ResourceLifecycleService {

  private final LifecycleEvents lifecycleEvents;
  private final LifecycleRefusals refusals;
  private final StateMachine<String, String> stateMachine;

  public ResourceLifecycleServiceImpl(
      LifecycleEvents lifecycleEvents,
      LifecycleRefusals refusals,
      @Qualifier("resourceStateMachine") StateMachine<String, String> stateMachine) {
    this.lifecycleEvents = lifecycleEvents;
    this.refusals = refusals;
    this.stateMachine = stateMachine;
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

  @Override
  public Map<String, Object> getStateMachineDiagram() {
    Map<String, Object> diagram = new HashMap<>();
    State<String, String> initialState = stateMachine.getInitialState();

    traverseState(initialState, diagram, stateMachine);

    return diagram;
  }

  private void traverseState(
      State<String, String> state,
      Map<String, Object> diagram,
      StateMachine<String, String> stateMachine) {
    Map<String, Object> transitions = new HashMap<>();
    String stateId = state.getId();

    for (Transition<String, String> transition : stateMachine.getTransitions()) {
      if (transition.getSource().getId().equals(stateId)) {
        Map<String, Object> transitionMap = new HashMap<>();
        transitionMap.put("target", transition.getTarget().getId());
        transitionMap.put("event", transition.getTrigger().getEvent());
        transitions.put(transition.getTrigger().getEvent(), transitionMap);
        traverseState(transition.getTarget(), transitionMap, stateMachine);
      }
    }

    if (!transitions.isEmpty()) {
      diagram.put(stateId, transitions);
    }
  }
}
