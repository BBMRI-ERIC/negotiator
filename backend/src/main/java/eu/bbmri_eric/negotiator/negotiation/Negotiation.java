package eu.bbmri_eric.negotiator.negotiation;

import eu.bbmri_eric.negotiator.attachment.Attachment;
import eu.bbmri_eric.negotiator.common.AuditEntity;
import eu.bbmri_eric.negotiator.discovery.DiscoveryService;
import eu.bbmri_eric.negotiator.governance.organization.Organization;
import eu.bbmri_eric.negotiator.governance.resource.Resource;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences;
import eu.bbmri_eric.negotiator.lifecycle.WellKnownResourceStates;
import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationLifecycleRecord;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.NegotiationResourceLifecycleRecord;
import eu.bbmri_eric.negotiator.post.Post;
import eu.bbmri_eric.negotiator.user.Person;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.Type;
import org.hibernate.annotations.UuidGenerator;

/** A Core Entity representing a Negotiation between multiple parties about access to resources. */
@Entity
@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@Builder
@Convert(converter = JsonType.class, attributeName = "json")
@ToString
public class Negotiation extends AuditEntity {

  @Id
  @GeneratedValue(generator = "uuid")
  @UuidGenerator
  @Column(name = "id")
  private String id;

  @Column(name = "display_id", insertable = false)
  private String displayId;

  @OneToMany(
      mappedBy = "negotiation",
      cascade = {CascadeType.MERGE, CascadeType.REMOVE})
  @Builder.Default
  private Set<Attachment> attachments = new HashSet<>();

  @OneToMany(
      mappedBy = "negotiation",
      cascade = {CascadeType.REMOVE})
  @Setter(AccessLevel.NONE)
  @Getter(AccessLevel.PUBLIC)
  @Builder.Default
  private Set<Post> posts = new HashSet<>();

  @Column(columnDefinition = "TEXT")
  private String humanReadable = "";

  @OneToMany(
      mappedBy = "id.negotiation",
      cascade = {CascadeType.PERSIST, CascadeType.REMOVE, CascadeType.MERGE},
      orphanRemoval = true)
  @NotNull
  @Builder.Default
  @Getter(AccessLevel.PRIVATE)
  @Setter(AccessLevel.PRIVATE)
  private Set<NegotiationResourceLink> resourcesLink = new HashSet<>();

  @Formula(value = "JSONB_PATH_QUERY_FIRST(payload::jsonb, '$.*.title') #>> '{}'")
  private String title;

  @Type(JsonType.class)
  @Column(columnDefinition = "json")
  @ColumnTransformer(read = "payload::text", write = "?::json")
  private String payload;

  private boolean publicPostsEnabled;

  private boolean privatePostsEnabled = false;

  /**
   * The name of the State this Negotiation's Lifecycle is in. A name rather than a type, because
   * the Definition Family the Lifecycle resolved to decides which States exist.
   */
  @Setter(AccessLevel.NONE)
  private String currentState;

  /**
   * The Definition Version Pin of this Negotiation's Lifecycle. Set once, when the Lifecycle
   * starts, so publishing a newer Definition Version never moves a Negotiation off the graph it
   * started on. Every stored Negotiation carries one. It is null only on a Negotiation being
   * created, until it is pinned.
   *
   * <p>A plain id rather than an association, so that read paths that load this entity cannot
   * traverse into the Lifecycle Definition graph.
   */
  @Setter(AccessLevel.NONE)
  @Column(updatable = false)
  private Long lifecycleDefinitionId;

  @OneToMany(cascade = {CascadeType.PERSIST, CascadeType.REMOVE, CascadeType.MERGE})
  @JoinColumn(name = "negotiation_id", referencedColumnName = "id")
  @Setter(AccessLevel.NONE)
  @Builder.Default
  private Set<NegotiationLifecycleRecord> lifecycleHistory = new HashSet<>();

  @OneToMany(cascade = {CascadeType.PERSIST, CascadeType.REMOVE, CascadeType.MERGE})
  @JoinColumn(name = "negotiation_id", referencedColumnName = "id")
  @Setter(AccessLevel.NONE)
  @Builder.Default
  private Set<NegotiationResourceLifecycleRecord> negotiationResourceLifecycleRecords =
      new HashSet<>();

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "discovery_service_id")
  @NotNull
  private DiscoveryService discoveryService;

  @ManyToMany(fetch = FetchType.LAZY)
  @JoinTable(
      name = "negotiation_collaborator_link",
      joinColumns = @JoinColumn(name = "negotiation_id"),
      inverseJoinColumns = @JoinColumn(name = "person_id"))
  @Builder.Default
  private Set<Person> collaborators = new HashSet<>();

  public boolean addCollaborator(Person person) {
    return this.collaborators.add(person);
  }

  public boolean removeCollaborator(Person person) {
    return this.collaborators.remove(person);
  }

  public void setAttachments(Set<Attachment> attachments) {
    if (attachments != null) {
      attachments.forEach(attachment -> attachment.setNegotiation(this));
      this.attachments = attachments;
    }
  }

  /**
   * Whether this Negotiation runs on its pinned Lifecycle Definition: it carries a Definition
   * Version Pin and a State to judge from. One that does not is still run by the old state machine.
   */
  public boolean hasStartedLifecycle() {
    return lifecycleDefinitionId != null && currentState != null;
  }

  /**
   * Records the Definition Version Pin of this Negotiation's Lifecycle. A pin never changes, so a
   * Negotiation that already carries one refuses another.
   *
   * @throws IllegalStateException if this Negotiation is already pinned
   */
  public void pin(long definitionVersionId) {
    if (this.lifecycleDefinitionId != null) {
      throw new IllegalStateException(
          "Negotiation %s is already pinned to Definition Version %d"
              .formatted(id, lifecycleDefinitionId));
    }
    this.lifecycleDefinitionId = definitionVersionId;
  }

  /**
   * Moves this Negotiation's Lifecycle to the State with this name and appends its Lifecycle
   * Record, which references that State in the pinned Definition Version.
   *
   * @param stateName the name of the State reached
   * @param lifecycle finds the State the Record references
   * @throws IllegalStateException if this Negotiation carries no Definition Version Pin, because
   *     the Record would have no version to find its State in, or if the pinned version declares no
   *     State of that name
   */
  public void setCurrentState(String stateName, LifecycleReferences lifecycle) {
    if (lifecycleDefinitionId == null) {
      throw new IllegalStateException(
          "Negotiation %s carries no Definition Version Pin to find the State %s in"
              .formatted(id, stateName));
    }
    long reached = lifecycle.stateId(lifecycleDefinitionId, stateName);
    this.currentState = stateName;
    this.lifecycleHistory.add(NegotiationLifecycleRecord.reaching(reached));
  }

  /**
   * Gets the current state for a liked Resource.
   *
   * @param resourceId the source/external ID of the Resource. Not the internal ID!
   * @return name of the current state of the resource, null if the resource has no state
   * @throws java.lang.IllegalArgumentException if the resource is not part of the Negotiation
   */
  public String getCurrentStateForResource(String resourceId) {
    return linkFor(resourceId).getCurrentState();
  }

  /**
   * The link row for one of this Negotiation's Resources, found by the Resource's source id. Every
   * per-Resource accessor goes through it, so a missing Resource always fails the same way.
   *
   * @param resourceId the source/external ID of the Resource. Not the internal ID!
   * @throws java.lang.IllegalArgumentException if the resource is not part of the Negotiation
   */
  private NegotiationResourceLink linkFor(String resourceId) {
    return this.resourcesLink.stream()
        .filter(link -> link.getResource().getSourceId().equals(resourceId))
        .findFirst()
        .orElseThrow(
            () ->
                new IllegalArgumentException(
                    "Resource %s is not part of this negotiation".formatted(resourceId)));
  }

  /**
   * The Definition Version Pin of a linked Resource's Lifecycle, so that callers judge the Resource
   * against its pinned graph rather than the active Definition Version.
   *
   * <p>Returns a {@code Long} because an Unstarted Lifecycle has no pin, and the caller has to see
   * that case rather than hit an unboxing failure.
   *
   * @param resourceId the source/external ID of the Resource. Not the internal ID!
   * @return the pinned Definition Version's row id, or null if this Resource's Lifecycle is
   *     unpinned
   * @throws java.lang.IllegalArgumentException if the resource is not part of the Negotiation
   */
  public Long getLifecycleDefinitionIdForResource(String resourceId) {
    return linkFor(resourceId).getLifecycleDefinitionId();
  }

  /**
   * Records the Definition Version Pin of a linked Resource's Lifecycle. Spawn does this once per
   * Resource, and a pin never changes afterwards.
   *
   * @param resourceId the source/external ID of the Resource. Not the internal ID!
   * @throws java.lang.IllegalArgumentException if the resource is not part of the Negotiation
   * @throws java.lang.IllegalStateException if the Resource is already pinned
   */
  public void pinResource(String resourceId, long definitionVersionId) {
    linkFor(resourceId).pin(definitionVersionId);
  }

  /**
   * Sets the current state for a liked Resource, naming the State as a string, and appends its
   * Lifecycle Record, except on arriving at {@code SUBMITTED}.
   *
   * <p>The Record references the State in the Resource's pinned Definition Version. A link holds a
   * State only once it is pinned, so a Record on a link with no pin is a broken invariant.
   *
   * @param resourceId the source/external ID of the Resource. Not the internal ID!
   * @param state the name of the State to be set.
   * @param lifecycle finds the State the Record references
   * @throws IllegalStateException if the link has no Definition Version Pin, or its version
   *     declares no State of that name
   */
  public void setStateForResource(String resourceId, String state, LifecycleReferences lifecycle) {
    NegotiationResourceLink link = linkFor(resourceId);
    if (!state.equals(WellKnownResourceStates.SUBMITTED)) {
      appendResourceRecord(link, state, lifecycle);
    }
    link.setCurrentState(state);
  }

  /**
   * Appends the Record of a linked Resource reaching a State, before the link moves, so that a
   * State the version lacks leaves the link where it was.
   */
  private void appendResourceRecord(
      NegotiationResourceLink link, String state, LifecycleReferences lifecycle) {
    Long pin = link.getLifecycleDefinitionId();
    if (pin == null) {
      throw new IllegalStateException(
          "Resource %s of Negotiation %s has no Definition Version Pin, so it cannot reach %s"
              .formatted(link.getResource().getSourceId(), getId(), state));
    }
    long reached = lifecycle.stateId(pin, state);
    NegotiationResourceLifecycleRecord record =
        NegotiationResourceLifecycleRecord.reaching(link.getResource(), reached);
    record.setCreationDate(LocalDateTime.now());
    record.setModifiedDate(LocalDateTime.now());
    this.negotiationResourceLifecycleRecords.add(record);
  }

  public Set<Resource> getResources() {
    return getResourcesLink().stream()
        .map(NegotiationResourceLink::getResource)
        .collect(Collectors.toSet());
  }

  /**
   * Get all organizations involved in the Negotiation.
   *
   * @return a set of involved Organizations
   */
  public Set<Organization> getOrganizations() {
    return getResourcesLink().stream()
        .map(NegotiationResourceLink::getResource)
        .collect(Collectors.toSet())
        .stream()
        .map(Resource::getOrganization)
        .collect(Collectors.toSet());
  }

  /**
   * Set all the resources linked to the Negotiation. This operation will also clear their
   * state.Consider using {@link
   * #addResource(eu.bbmri_eric.negotiator.governance.resource.Resource)}
   *
   * @param resources to be linked.
   */
  public void setResources(Set<Resource> resources) {
    this.resourcesLink.clear();
    resources.forEach(this::addResource);
  }

  /**
   * Link a resource to the Negotiation with null state. If resource is already linked, the
   * Resources remain unchanged.
   *
   * @param resource to be linked.
   */
  public boolean addResource(Resource resource) {
    return this.resourcesLink.add(new NegotiationResourceLink(this, resource, null));
  }

  /**
   * Link resources to the negotiation. Calls {@link
   * #addResource(eu.bbmri_eric.negotiator.governance.resource.Resource)} for each resource.
   *
   * @param resources to be linked.
   * @return true if all resources were added, false otherwise.
   */
  public boolean addResources(Set<Resource> resources) {
    boolean allAdded = true;
    for (Resource resource : resources) {
      allAdded &= addResource(resource);
    }
    return allAdded;
  }

  /**
   * Remove a resource from the Negotiation.
   *
   * @param resource to be removed.
   * @return true if the resource was removed, false otherwise
   */
  public boolean removeResource(Resource resource) {
    return this.resourcesLink.removeIf(link -> link.getResource().getId().equals(resource.getId()));
  }

  public static CustomNegotiationBuilder builder() {
    return new CustomNegotiationBuilder();
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    Negotiation negotiation = (Negotiation) o;
    return Objects.equals(getId(), negotiation.getId());
  }

  @Override
  public int hashCode() {
    return Objects.hash(getId());
  }

  public static class NegotiationBuilder {
    public NegotiationBuilder resources(Set<Resource> resources) {
      return this;
    }
  }
}
