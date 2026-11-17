package eu.bbmri_eric.negotiator.negotiation;

import eu.bbmri_eric.negotiator.governance.resource.Resource;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
public class NegotiationResourceLink {
  @EmbeddedId private NegotiationResourceLinkId id;

  /**
   * The name of the State this Resource's Lifecycle is in. A name rather than a type, for the
   * reason {@link Negotiation#getCurrentState()} gives.
   */
  private String currentState;

  /**
   * The Definition Version Pin of this Resource's Lifecycle. Per link rather than per Negotiation,
   * because two Resources of one Negotiation may resolve to different Definition Families. Set
   * once, at Spawn, through {@link #pin}. Null on an Unstarted Lifecycle.
   *
   * <p>A plain id rather than an association, so that read paths that load this entity cannot
   * traverse into the Lifecycle Definition graph.
   */
  @Setter(AccessLevel.NONE)
  private Long lifecycleDefinitionId;

  public NegotiationResourceLink(Negotiation negotiation, Resource resource, String currentState) {
    this(negotiation, resource, currentState, null);
  }

  /** A link whose Resource Lifecycle has already resolved its Definition Version. */
  public NegotiationResourceLink(
      Negotiation negotiation, Resource resource, String currentState, Long lifecycleDefinitionId) {
    this.id = new NegotiationResourceLinkId(negotiation, resource);
    this.currentState = currentState;
    this.lifecycleDefinitionId = lifecycleDefinitionId;
  }

  /**
   * Records the Definition Version Pin of this Resource's Lifecycle. A pin never changes, so a link
   * that already carries one refuses another.
   *
   * @throws IllegalStateException if this link is already pinned
   */
  void pin(long definitionVersionId) {
    if (this.lifecycleDefinitionId != null) {
      throw new IllegalStateException(
          "Resource %s of Negotiation %s is already pinned to Definition Version %d"
              .formatted(
                  getResource().getSourceId(), getNegotiation().getId(), lifecycleDefinitionId));
    }
    this.lifecycleDefinitionId = definitionVersionId;
  }

  public Negotiation getNegotiation() {
    return this.id.getNegotiation();
  }

  public Resource getResource() {
    return this.id.getResource();
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (o == null || getClass() != o.getClass()) return false;
    NegotiationResourceLink link = (NegotiationResourceLink) o;
    return Objects.equals(id, link.id);
  }

  @Override
  public int hashCode() {
    return Objects.hashCode(id);
  }
}
