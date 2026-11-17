package eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation;

import eu.bbmri_eric.negotiator.common.AuditEntity;
import eu.bbmri_eric.negotiator.negotiation.NegotiationTimelineEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Builder
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Entity
public final class NegotiationLifecycleRecord extends AuditEntity
    implements NegotiationTimelineEvent {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long id;

  /**
   * The row id of the State reached, in the Definition Version the Negotiation is pinned to. A
   * plain id rather than an association, because the State belongs to the Lifecycle.
   */
  @Column(name = "state_id", nullable = false, updatable = false)
  private Long stateId;

  /**
   * A record of the Negotiation reaching this State.
   *
   * @param stateId the row id of the State reached, in the Negotiation's pinned Definition Version
   */
  public static NegotiationLifecycleRecord reaching(long stateId) {
    return NegotiationLifecycleRecord.builder().stateId(stateId).build();
  }

  @Override
  public String getTriggeredBy() {
    return getCreatedBy().getName();
  }

  @Override
  public String getText(String stateLabel) {
    return "%s changed the status of the Negotiation to %s".formatted(getTriggeredBy(), stateLabel);
  }

  @Override
  public LocalDateTime getTimestamp() {
    return getCreationDate();
  }
}
