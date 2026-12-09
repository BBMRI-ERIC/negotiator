package eu.bbmri_eric.negotiator.notification.internal;

import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.ResourceStateChangeEvent;
import eu.bbmri_eric.negotiator.notification.NotificationCreateDTO;
import eu.bbmri_eric.negotiator.notification.NotificationService;
import jakarta.transaction.Transactional;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class ResourceStateChangeHandler implements NotificationStrategy<ResourceStateChangeEvent> {

  public static final String TITLE = "Request Status update";
  public static final String BODY =
      "Resource %s had a change of status in your request %s, from %s to %s";
  private final NegotiationRepository negotiationRepository;
  private final NotificationService notificationService;
  private final LifecycleDescriptions lifecycleDescriptions;

  public ResourceStateChangeHandler(
      NegotiationRepository negotiationRepository,
      NotificationService notificationService,
      LifecycleDescriptions lifecycleDescriptions) {
    this.negotiationRepository = negotiationRepository;
    this.notificationService = notificationService;
    this.lifecycleDescriptions = lifecycleDescriptions;
  }

  @Override
  public Class<ResourceStateChangeEvent> getSupportedEventType() {
    return ResourceStateChangeEvent.class;
  }

  @Override
  @Transactional
  public void notify(ResourceStateChangeEvent event) {
    Negotiation negotiation =
        negotiationRepository
            .findById(event.getNegotiationId())
            .orElseThrow(() -> new EntityNotFoundException(event.getNegotiationId()));
    notificationService.createNotifications(
        new NotificationCreateDTO(
            List.of(negotiation.getCreatedBy().getId()),
            TITLE,
            BODY.formatted(
                event.getResourceId(),
                negotiation.getTitle(),
                stateLabel(event, event.getFromState()),
                stateLabel(event, event.getToState())),
            event.getNegotiationId()));
  }

  /** Both States are read in the Definition Version the Resource's link is pinned to. */
  private String stateLabel(ResourceStateChangeEvent event, String stateName) {
    return lifecycleDescriptions
        .state(LifecycleRef.resource(event.getNegotiationId(), event.getResourceId()), stateName)
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "The pinned Definition Version of Resource %s declares no State %s"
                        .formatted(event.getResourceId(), stateName)))
        .label();
  }
}
