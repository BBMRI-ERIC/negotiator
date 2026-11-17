package eu.bbmri_eric.negotiator.negotiation.state_machine.resource;

import eu.bbmri_eric.negotiator.common.AuditEntity;
import eu.bbmri_eric.negotiator.governance.resource.Resource;
import eu.bbmri_eric.negotiator.negotiation.NegotiationTimelineEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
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
public class NegotiationResourceLifecycleRecord extends AuditEntity
    implements NegotiationTimelineEvent {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long id;

  @ManyToOne
  @JoinColumn(name = "resource_id", referencedColumnName = "id")
  private Resource resource;

  /**
   * The row id of the State reached, in the Definition Version the Resource is pinned to, or for a
   * Resource with no pin in the version active when the Record was written. A plain id rather than
   * an association, because the State belongs to the Lifecycle.
   */
  @Column(name = "state_id", nullable = false, updatable = false)
  private Long stateId;

  /**
   * A record of a Resource reaching this State.
   *
   * @param resource the Resource whose State changed
   * @param stateId the row id of the State reached
   */
  public static NegotiationResourceLifecycleRecord reaching(Resource resource, long stateId) {
    return NegotiationResourceLifecycleRecord.builder().resource(resource).stateId(stateId).build();
  }

  @Override
  public String getTriggeredBy() {
    return getCreatedBy().getName();
  }

  @Override
  public String getText(String stateLabel) {
    return "%s changed the status of %s to %s"
        .formatted(getTriggeredBy(), resource.getSourceId(), stateLabel);
  }

  @Override
  public LocalDateTime getTimestamp() {
    return getCreationDate();
  }
}
