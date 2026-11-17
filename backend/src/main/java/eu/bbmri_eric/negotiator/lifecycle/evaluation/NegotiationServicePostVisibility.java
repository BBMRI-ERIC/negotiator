package eu.bbmri_eric.negotiator.lifecycle.evaluation;

import eu.bbmri_eric.negotiator.negotiation.NegotiationService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Sets the post flags through {@link NegotiationService}, the way the old Negotiation actions do.
 *
 * <p>It runs inside the move's transaction, so the flags and the new State commit or roll back
 * together.
 */
@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
class NegotiationServicePostVisibility implements PostVisibility {

  private final NegotiationService negotiationService;

  @Override
  public void setPublicPostsEnabled(String negotiationId, boolean enabled) {
    negotiationService.setPublicPostsEnabled(negotiationId, enabled);
  }

  @Override
  public void setPrivatePostsEnabled(String negotiationId, boolean enabled) {
    negotiationService.setPrivatePostsEnabled(negotiationId, enabled);
  }
}
