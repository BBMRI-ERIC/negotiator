package eu.bbmri_eric.negotiator.notification.internal;

import eu.bbmri_eric.negotiator.negotiation.NewResourcesAddedEvent;
import jakarta.transaction.Transactional;
import lombok.extern.apachecommons.CommonsLog;
import org.springframework.stereotype.Component;

/**
 * Starts the Lifecycles of Resources linked to a Negotiation that is already IN_PROGRESS, pinning
 * them against the versions active now, and notifies their representatives.
 */
@Component
@CommonsLog
class UpdatedResourcesHandler implements NotificationStrategy<NewResourcesAddedEvent> {

  private final ResourceNotificationService resourceNotificationService;

  UpdatedResourcesHandler(ResourceNotificationService resourceNotificationService) {
    this.resourceNotificationService = resourceNotificationService;
  }

  @Override
  public Class<NewResourcesAddedEvent> getSupportedEventType() {
    return NewResourcesAddedEvent.class;
  }

  @Override
  @Transactional
  public void notify(NewResourcesAddedEvent event) {
    resourceNotificationService.startResourceLifecyclesAndNotify(event.getNegotiationId());
  }
}
