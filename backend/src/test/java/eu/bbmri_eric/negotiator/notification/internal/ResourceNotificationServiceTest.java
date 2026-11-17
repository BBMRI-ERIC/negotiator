package eu.bbmri_eric.negotiator.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.lifecycle.Spawn;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.notification.NotificationCreateDTO;
import eu.bbmri_eric.negotiator.notification.NotificationService;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Starting Resource Lifecycles is {@link Spawn}'s job, and its integration tests cover what it
 * writes. This class checks only the decision around it: whether Spawn runs, and who is told.
 */
@ExtendWith(MockitoExtension.class)
class ResourceNotificationServiceTest {

  private static final String NEGOTIATION_ID = "NEG-123";

  @Mock private NotificationService notificationService;
  @Mock private NegotiationRepository negotiationRepository;
  @Mock private Spawn spawn;

  private ResourceNotificationService service;

  @BeforeEach
  void setUp() {
    service = new ResourceNotificationService(notificationService, negotiationRepository, spawn);
  }

  @Test
  void startResourceLifecyclesAndNotify_WhenNegotiationNotFound_ThrowsEntityNotFoundException() {
    when(negotiationRepository.findById(NEGOTIATION_ID)).thenReturn(Optional.empty());

    assertThrows(
        EntityNotFoundException.class,
        () -> service.startResourceLifecyclesAndNotify(NEGOTIATION_ID));

    verifyNoInteractions(spawn, notificationService);
  }

  @Test
  void startResourceLifecyclesAndNotify_WhenNegotiationNotInProgress_StartsNothing() {
    negotiationIn("SUBMITTED");

    service.startResourceLifecyclesAndNotify(NEGOTIATION_ID);

    verifyNoInteractions(spawn, notificationService);
  }

  @Test
  void startResourceLifecyclesAndNotify_WhenInProgress_NotifiesTheRepresentativesSpawnContacted() {
    negotiationIn("IN_PROGRESS");
    when(spawn.startResourceLifecycles(NEGOTIATION_ID))
        .thenReturn(new Spawn.Started(Set.of("resource-1", "resource-2"), Set.of(1L, 2L)));

    service.startResourceLifecyclesAndNotify(NEGOTIATION_ID);

    ArgumentCaptor<NotificationCreateDTO> captor =
        ArgumentCaptor.forClass(NotificationCreateDTO.class);
    verify(notificationService).createNotifications(captor.capture());
    NotificationCreateDTO notification = captor.getValue();
    assertThat(notification.getUserIds()).containsExactlyInAnyOrder(1L, 2L);
    assertThat(notification.getTitle()).isEqualTo("New Negotiation Request");
    assertThat(notification.getBody())
        .isEqualTo(
            "A new negotiation request requires your attention. Please review the details and"
                + " respond accordingly.");
    assertThat(notification.getNegotiationId()).isEqualTo(NEGOTIATION_ID);
  }

  @Test
  void startResourceLifecyclesAndNotify_WhenSpawnContactedNobody_DoesNotCreateNotifications() {
    negotiationIn("IN_PROGRESS");
    when(spawn.startResourceLifecycles(NEGOTIATION_ID))
        .thenReturn(new Spawn.Started(Set.of("resource-1"), Set.of()));

    service.startResourceLifecyclesAndNotify(NEGOTIATION_ID);

    verify(notificationService, never()).createNotifications(any());
  }

  private void negotiationIn(String state) {
    Negotiation negotiation = new Negotiation();
    negotiation.setCurrentState(state);
    when(negotiationRepository.findById(NEGOTIATION_ID)).thenReturn(Optional.of(negotiation));
  }
}
