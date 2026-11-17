package eu.bbmri_eric.negotiator.notification.internal;

import eu.bbmri_eric.negotiator.lifecycle.ResourceLifecyclesSpawnedEvent;
import org.springframework.stereotype.Component;

/** Tells the representatives Spawn contacted that a request now needs their attention. */
@Component
class ResourceLifecyclesSpawnedHandler
    implements NotificationStrategy<ResourceLifecyclesSpawnedEvent> {

  private final ResourceNotificationService resourceNotificationService;

  ResourceLifecyclesSpawnedHandler(ResourceNotificationService resourceNotificationService) {
    this.resourceNotificationService = resourceNotificationService;
  }

  @Override
  public Class<ResourceLifecyclesSpawnedEvent> getSupportedEventType() {
    return ResourceLifecyclesSpawnedEvent.class;
  }

  @Override
  public void notify(ResourceLifecyclesSpawnedEvent event) {
    resourceNotificationService.notifyRepresentatives(
        event.getNegotiationId(), event.getContactedRepresentatives());
  }
}
