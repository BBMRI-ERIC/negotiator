package eu.bbmri_eric.negotiator.notification.internal;

import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.lifecycle.Spawn;
import eu.bbmri_eric.negotiator.lifecycle.WellKnownNegotiationStates;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.notification.NotificationCreateDTO;
import eu.bbmri_eric.negotiator.notification.NotificationService;
import java.util.Collection;
import java.util.List;
import lombok.extern.apachecommons.CommonsLog;
import org.springframework.stereotype.Service;

/** Starts Resource Lifecycles when Resource work begins, and tells their representatives. */
@Service
@CommonsLog
class ResourceNotificationService {

  static final String BODY =
      "A new negotiation request requires your attention. Please review the details and respond accordingly.";
  static final String TITLE = "New Negotiation Request";

  private final NotificationService notificationService;
  private final NegotiationRepository negotiationRepository;
  private final Spawn spawn;

  ResourceNotificationService(
      NotificationService notificationService,
      NegotiationRepository negotiationRepository,
      Spawn spawn) {
    this.notificationService = notificationService;
    this.negotiationRepository = negotiationRepository;
    this.spawn = spawn;
  }

  /**
   * Starts the Resource Lifecycles of an IN_PROGRESS Negotiation that have not started, through
   * {@link Spawn}, and notifies the representatives it contacted. Does nothing for a Negotiation in
   * any other State.
   */
  public void startResourceLifecyclesAndNotify(String negotiationId) {
    Negotiation negotiation = findNegotiation(negotiationId);
    if (!WellKnownNegotiationStates.IN_PROGRESS.equals(negotiation.getCurrentState())) {
      return;
    }
    Spawn.Started started = spawn.startResourceLifecycles(negotiationId);
    notifyRepresentatives(negotiationId, started.contactedRepresentatives());
  }

  private Negotiation findNegotiation(String negotiationId) {
    return negotiationRepository
        .findById(negotiationId)
        .orElseThrow(() -> new EntityNotFoundException(negotiationId));
  }

  /** Tells each representative that a request now needs their attention. */
  void notifyRepresentatives(String negotiationId, Collection<Long> representativeIds) {
    if (!representativeIds.isEmpty()) {
      NotificationCreateDTO notification =
          new NotificationCreateDTO(List.copyOf(representativeIds), TITLE, BODY, negotiationId);
      notificationService.createNotifications(notification);
      log.info(
          "Notified "
              + representativeIds.size()
              + " representatives about new negotiation: "
              + negotiationId);
    }
  }
}
