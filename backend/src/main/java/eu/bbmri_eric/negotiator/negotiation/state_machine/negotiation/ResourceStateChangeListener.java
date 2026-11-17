package eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation;

import eu.bbmri_eric.negotiator.common.AuthenticatedUserContext;
import eu.bbmri_eric.negotiator.governance.resource.ResourceService;
import eu.bbmri_eric.negotiator.governance.resource.dto.ResourceWithStatusDTO;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.NegotiationResourceState;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.ResourceStateChangeEvent;
import jakarta.transaction.Transactional;
import java.util.List;
import lombok.extern.apachecommons.CommonsLog;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Listener for Resource State changes.
 *
 * <p>It leaves a Negotiation that has started its pinned Lifecycle alone: that one concludes
 * through Feedback, from its own definition, and concluding it here as well would conclude it
 * twice.
 */
@Component
@CommonsLog
public class ResourceStateChangeListener {
  private final NegotiationLifecycleService negotiationLifecycleService;
  private final ResourceService resourceService;
  private final AuthenticatedUserContext authenticatedUserContext;
  private final NegotiationRepository negotiationRepository;

  public ResourceStateChangeListener(
      NegotiationLifecycleService negotiationLifecycleService,
      ResourceService resourceService,
      AuthenticatedUserContext authenticatedUserContext,
      NegotiationRepository negotiationRepository) {
    this.negotiationLifecycleService = negotiationLifecycleService;
    this.resourceService = resourceService;
    this.authenticatedUserContext = authenticatedUserContext;
    this.negotiationRepository = negotiationRepository;
  }

  @EventListener(ResourceStateChangeEvent.class)
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(Transactional.TxType.REQUIRES_NEW)
  public void onResourceStateChangeEvent(ResourceStateChangeEvent event) {
    if (runsOnItsLifecycle(event.getNegotiationId())) {
      return;
    }
    log.info(
        "Resource %s in Negotiation %s had a change of status from %s to %s"
            .formatted(
                event.getResourceId(),
                event.getNegotiationId(),
                event.getFromState(),
                event.getToState()));
    List<ResourceWithStatusDTO> resources =
        resourceService.findAllInNegotiation(event.getNegotiationId());
    if (resources.stream().allMatch(resource -> isDelivered(resource) || isUnavailable(resource))) {
      authenticatedUserContext.runAsSystemUser(() -> concludeNegotiation(event));
    }
  }

  private boolean runsOnItsLifecycle(String negotiationId) {
    return negotiationRepository
        .findById(negotiationId)
        .map(Negotiation::hasStartedLifecycle)
        .orElse(false);
  }

  private void concludeNegotiation(ResourceStateChangeEvent event) {
    negotiationLifecycleService.sendEvent(
        event.getNegotiationId(), NegotiationEvent.CONCLUDE.name());
  }

  private static boolean isUnavailable(ResourceWithStatusDTO resource) {
    return resource.getCurrentState().equals(NegotiationResourceState.RESOURCE_UNAVAILABLE.name());
  }

  private static boolean isDelivered(ResourceWithStatusDTO resource) {
    return resource
        .getCurrentState()
        .equals(NegotiationResourceState.RESOURCE_MADE_AVAILABLE.name());
  }
}
