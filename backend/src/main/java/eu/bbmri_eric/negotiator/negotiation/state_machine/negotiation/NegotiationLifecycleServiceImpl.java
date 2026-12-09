package eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation;

import eu.bbmri_eric.negotiator.common.AuthenticatedUserContext;
import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.common.exceptions.ForbiddenRequestException;
import eu.bbmri_eric.negotiator.common.exceptions.WrongRequestException;
import eu.bbmri_eric.negotiator.lifecycle.FiringOutcome;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleEvents;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.WellKnownNegotiationStates;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.negotiation.state_machine.LifecycleRefusals;
import eu.bbmri_eric.negotiator.post.Post;
import eu.bbmri_eric.negotiator.post.PostRepository;
import eu.bbmri_eric.negotiator.post.PostType;
import eu.bbmri_eric.negotiator.user.PersonRepository;
import java.time.LocalDateTime;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fires Events at a Negotiation's own Lifecycle through {@link LifecycleEvents}, on behalf of the
 * signed-in person.
 *
 * <p>Only the Negotiation's creator or an administrator may fire at all. That is checked first, so
 * anyone else gets the 403 before the current State is looked at.
 *
 * <p>Around a permitted move this writes what a request carries beyond the Event: a public Post
 * from a non-empty message, sent by the signed-in person and named on the published state change,
 * and a fresh creation date on arriving at {@code SUBMITTED}. Everything runs in one transaction,
 * so a refusal, thrown as the exception {@link LifecycleRefusals} gives, undoes the Post too, and
 * the state change reaches after-commit listeners only once the move and the Post are committed.
 */
@Service
@RequiredArgsConstructor
public class NegotiationLifecycleServiceImpl implements NegotiationLifecycleService {

  private final NegotiationRepository negotiationRepository;
  private final PostRepository postRepository;
  private final PersonRepository personRepository;
  private final LifecycleDescriptions lifecycleDescriptions;
  private final LifecycleEvents lifecycleEvents;
  private final LifecycleRefusals refusals;

  /** Empty for anyone who is neither the creator nor an administrator. */
  @Override
  @Transactional(readOnly = true)
  public Set<String> getPossibleEvents(String negotiationId) throws EntityNotFoundException {
    if (!isCreatorOrAdmin(negotiationId)) {
      return Set.of();
    }
    return lifecycleEvents.possibleEvents(LifecycleRef.negotiation(negotiationId));
  }

  @Override
  @Transactional
  public String sendEvent(String negotiationId, String event)
      throws WrongRequestException, EntityNotFoundException {
    return fire(negotiationId, event, null);
  }

  @Override
  @Transactional
  public String sendEvent(String negotiationId, String event, String message)
      throws WrongRequestException, EntityNotFoundException {
    return fire(negotiationId, event, message);
  }

  /**
   * The Post is written before firing, because the published state change must name it. A refusal
   * is thrown inside the transaction, so the Post goes with it.
   *
   * <p>The Event's label is read first, and that is also the check that the Event is known: one the
   * Negotiation's Definition Version does not declare fails with {@link IllegalArgumentException}
   * before anyone's rights are checked. For a Negotiation that does not exist the label comes from
   * the active version, so a caller who may not fire cannot tell a missing Negotiation from a
   * forbidden one.
   */
  private String fire(String negotiationId, String event, @Nullable String message) {
    String notAllowed =
        "You are not allowed to %s the Negotiation"
            .formatted(eventLabel(negotiationId, event).toLowerCase());
    if (!isCreatorOrAdmin(negotiationId)) {
      throw new ForbiddenRequestException(notAllowed);
    }
    LifecycleRef lifecycle = LifecycleRef.negotiation(negotiationId);
    String postId = message == null || message.isEmpty() ? null : postFrom(negotiationId, message);
    return switch (lifecycleEvents.fire(lifecycle, event, postId)) {
      case FiringOutcome.Moved moved -> {
        if (WellKnownNegotiationStates.SUBMITTED.equals(moved.toState())) {
          negotiation(negotiationId).setCreationDate(LocalDateTime.now());
        }
        yield moved.toState();
      }
      case FiringOutcome.Refused refused -> throw refusals.exceptionFor(lifecycle, event, refused);
    };
  }

  private String postFrom(String negotiationId, String message) {
    Long senderId = AuthenticatedUserContext.getCurrentlyAuthenticatedUserInternalId();
    Post post =
        Post.builder()
            .negotiation(negotiation(negotiationId))
            .text(message)
            .type(PostType.PUBLIC)
            .build();
    post.setCreatedBy(personRepository.findById(senderId).orElse(null));
    post.setCreationDate(LocalDateTime.now());
    return postRepository.save(post).getId();
  }

  private Negotiation negotiation(String negotiationId) {
    return negotiationRepository
        .findById(negotiationId)
        .orElseThrow(() -> new EntityNotFoundException(negotiationId));
  }

  /** Resolves the caller before reading their roles, so a missing caller fails as such. */
  private boolean isCreatorOrAdmin(String negotiationId) {
    Long userId;
    try {
      userId = AuthenticatedUserContext.getCurrentlyAuthenticatedUserInternalId();
    } catch (ClassCastException e) {
      throw new ForbiddenRequestException("You are not allowed to perform this action");
    }
    return AuthenticatedUserContext.getRoles().contains("ROLE_ADMIN")
        || negotiationRepository.existsByIdAndCreatedBy_Id(negotiationId, userId);
  }

  private String eventLabel(String negotiationId, String event) {
    return lifecycleDescriptions
        .eventPinnedOrActive(LifecycleRef.negotiation(negotiationId), event)
        .map(LifecycleDescriptions.Description::label)
        .orElseThrow(() -> new IllegalArgumentException("Unknown Negotiation Event: " + event));
  }
}
