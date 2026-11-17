package eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.post.Post;
import eu.bbmri_eric.negotiator.post.PostRepository;
import eu.bbmri_eric.negotiator.post.PostType;
import eu.bbmri_eric.negotiator.user.Person;
import eu.bbmri_eric.negotiator.user.PersonRepository;
import jakarta.transaction.Transactional;
import java.time.LocalDateTime;
import java.util.Objects;
import lombok.extern.apachecommons.CommonsLog;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.lang.Nullable;
import org.springframework.messaging.Message;
import org.springframework.statemachine.StateMachine;
import org.springframework.statemachine.recipes.persist.PersistStateMachineHandler;
import org.springframework.statemachine.state.State;
import org.springframework.statemachine.transition.Transition;
import org.springframework.stereotype.Service;

/** Listener for changes in the Negotiation lifecycle state machine. */
@Service("persistListener")
@CommonsLog
public class PersistStateChangeListener
    implements PersistStateMachineHandler.PersistStateChangeListener {

  NegotiationRepository negotiationRepository;
  PersonRepository personRepository;
  ApplicationEventPublisher eventPublisher;
  PostRepository postRepository;
  LifecycleReferences lifecycleReferences;

  public PersistStateChangeListener(
      NegotiationRepository negotiationRepository,
      PersonRepository personRepository,
      PostRepository postRepository,
      ApplicationEventPublisher eventPublisher,
      LifecycleReferences lifecycleReferences) {
    this.negotiationRepository = negotiationRepository;
    this.personRepository = personRepository;
    this.postRepository = postRepository;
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
    String negotiationId = message.getHeaders().get("negotiationId", String.class);
    String postBody = message.getHeaders().get("postBody", String.class);
    Long postSenderId = message.getHeaders().get("postSenderId", Long.class);

    Negotiation negotiation = getNegotiation(negotiationId);
    if (negotiation == null) {
      throw new IllegalStateException(
          "Negotiation state change was triggered for a non-existing negotiation with ID: "
              + negotiationId);
    }
    updateNegotiationStatus(state, negotiation);

    Post post = null;
    if (Objects.nonNull(postSenderId) && Objects.nonNull(postBody) && !postBody.isEmpty()) {
      post = createPostFromMessage(postSenderId, negotiation, postBody);
    }
    publishChangeEvent(state, transition, negotiationId, post);
  }

  /**
   * Publishes the change as three names. The {@code valueOf} calls act as a check, so a Spring
   * Statemachine id that the enums do not know publishes no event.
   */
  private void publishChangeEvent(
      State<String, String> state,
      Transition<String, String> transition,
      String negotiationId,
      Post post) {
    String event;
    String fromState;
    String toState;
    try {
      event = NegotiationEvent.valueOf(transition.getTrigger().getEvent()).name();
      fromState = NegotiationState.valueOf(transition.getSource().getId()).name();
      toState = NegotiationState.valueOf(state.getId()).name();
    } catch (IllegalArgumentException e) {
      log.error("Error publishing event about Negotiation status change", e);
      return;
    }

    String postId = post != null ? post.getId() : null;
    eventPublisher.publishEvent(
        new NegotiationStateChangeEvent(this, negotiationId, fromState, toState, event, postId));
  }

  private Post createPostFromMessage(Long postSenderId, Negotiation negotiation, String postBody) {
    Person postSender = personRepository.findById(postSenderId).orElse(null);
    Post postEntity =
        Post.builder().negotiation(negotiation).text(postBody).type(PostType.PUBLIC).build();
    postEntity.setCreatedBy(postSender);
    postEntity.setCreationDate(LocalDateTime.now());
    return postRepository.save(postEntity);
  }

  private void updateNegotiationStatus(State<String, String> state, Negotiation negotiation) {
    if (Objects.nonNull(negotiation)) {
      negotiation.setCurrentState(state.getId(), lifecycleReferences);
      if (negotiation.getCurrentState().equals(NegotiationState.SUBMITTED.name())) {
        negotiation.setCreationDate(LocalDateTime.now());
      }
      negotiationRepository.saveAndFlush(negotiation);
    }
  }

  @Nullable
  private Negotiation getNegotiation(String negotiationId) {
    Negotiation negotiation = null;
    if (Objects.nonNull(negotiationId)) {
      negotiation = negotiationRepository.findDetailedById(negotiationId).orElse(null);
    }
    return negotiation;
  }
}
