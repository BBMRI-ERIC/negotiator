package eu.bbmri_eric.negotiator.negotiation.state_machine.resource;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import jakarta.transaction.Transactional;
import java.util.Objects;
import java.util.Optional;
import lombok.NonNull;
import lombok.extern.apachecommons.CommonsLog;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.lang.Nullable;
import org.springframework.messaging.Message;
import org.springframework.statemachine.StateMachine;
import org.springframework.statemachine.recipes.persist.PersistStateMachineHandler;
import org.springframework.statemachine.state.State;
import org.springframework.statemachine.transition.Transition;
import org.springframework.statemachine.trigger.Trigger;
import org.springframework.stereotype.Service;

/** Listener for changes to the Resource State Machine. */
@Service("resourcePersistListener")
@CommonsLog
public class ResourcePersistStateChangeListener
    implements PersistStateMachineHandler.PersistStateChangeListener {

  private final NegotiationRepository negotiationRepository;
  private final ApplicationEventPublisher eventPublisher;
  private final LifecycleReferences lifecycleReferences;

  public ResourcePersistStateChangeListener(
      NegotiationRepository negotiationRepository,
      ApplicationEventPublisher eventPublisher,
      LifecycleReferences lifecycleReferences) {
    this.negotiationRepository = negotiationRepository;
    this.eventPublisher = eventPublisher;
    this.lifecycleReferences = lifecycleReferences;
  }

  @Override
  @Transactional
  public void onPersist(
      State<String, String> state,
      Message<String> message,
      Transition<String, String> transition,
      StateMachine<String, String> stateMachine) {
    String negotiationId = parseNegotiationIdFromMessage(message);
    String resourceId = parseResourceIdFromMessage(message);
    Optional<Negotiation> negotiation = getNegotiation(negotiationId);
    negotiation.ifPresent(value -> updateStateForResource(state, transition, value, resourceId));
  }

  @Nullable
  private static String parseNegotiationIdFromMessage(Message<String> message) {
    return message.getHeaders().get("negotiationId", String.class);
  }

  @Nullable
  private static String parseResourceIdFromMessage(Message<String> message) {
    return message.getHeaders().get("resourceId", String.class);
  }

  @NonNull
  private Optional<Negotiation> updateStateForResource(
      State<String, String> state,
      Transition<String, String> transition,
      Negotiation negotiation,
      String resourceId) {
    String fromState = negotiation.getCurrentStateForResource(resourceId);
    negotiation.setStateForResource(resourceId, state.getId(), lifecycleReferences);
    String toState = negotiation.getCurrentStateForResource(resourceId);
    String resourceEvent =
        Optional.ofNullable(transition)
            .map(Transition::getTrigger)
            .map(Trigger::getEvent)
            .map(event -> NegotiationResourceEvent.valueOf(event).name())
            .orElse(null);
    eventPublisher.publishEvent(
        new ResourceStateChangeEvent(
            this, negotiation.getId(), resourceId, fromState, toState, resourceEvent));
    return Optional.of(negotiationRepository.save(negotiation));
  }

  private Optional<Negotiation> getNegotiation(String negotiationId) {
    if (Objects.nonNull(negotiationId)) {
      return negotiationRepository.findById(negotiationId);
    }
    return Optional.empty();
  }
}
