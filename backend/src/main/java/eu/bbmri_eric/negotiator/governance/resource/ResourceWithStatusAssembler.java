package eu.bbmri_eric.negotiator.governance.resource;

import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;

import eu.bbmri_eric.negotiator.governance.resource.dto.ResourceWithStatusDTO;
import eu.bbmri_eric.negotiator.info_requirement.InformationRequirementController;
import eu.bbmri_eric.negotiator.info_requirement.InformationRequirementDTO;
import eu.bbmri_eric.negotiator.info_requirement.InformationRequirementService;
import eu.bbmri_eric.negotiator.info_submission.InformationSubmissionController;
import eu.bbmri_eric.negotiator.info_submission.InformationSubmissionService;
import eu.bbmri_eric.negotiator.info_submission.SubmittedInformationDTO;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.negotiation.NegotiationController;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.ResourceLifecycleService;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import lombok.NonNull;
import lombok.extern.apachecommons.CommonsLog;
import org.springframework.hateoas.CollectionModel;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.Link;
import org.springframework.hateoas.server.RepresentationModelAssembler;
import org.springframework.hateoas.server.mvc.WebMvcLinkBuilder;
import org.springframework.stereotype.Component;

@Component
@CommonsLog
public class ResourceWithStatusAssembler
    implements RepresentationModelAssembler<
        ResourceWithStatusDTO, EntityModel<ResourceWithStatusDTO>> {
  private final ResourceLifecycleService resourceLifecycleService;
  private final InformationRequirementService informationRequirementService;
  private final InformationSubmissionService informationSubmissionService;
  private final LifecycleDescriptions lifecycleDescriptions;
  private static List<InformationRequirementDTO> requirementsCache = new ArrayList<>();
  private List<SubmittedInformationDTO> submittedInformationCache = new ArrayList<>();

  public ResourceWithStatusAssembler(
      ResourceLifecycleService resourceLifecycleService,
      InformationRequirementService informationRequirementService,
      InformationSubmissionService informationSubmissionService,
      LifecycleDescriptions lifecycleDescriptions) {
    this.resourceLifecycleService = resourceLifecycleService;
    this.informationRequirementService = informationRequirementService;
    this.informationSubmissionService = informationSubmissionService;
    this.lifecycleDescriptions = lifecycleDescriptions;
  }

  @Override
  public @NonNull EntityModel<ResourceWithStatusDTO> toModel(
      @NonNull ResourceWithStatusDTO entity) {
    requirementsCache = informationRequirementService.getAllInformationRequirements();
    submittedInformationCache =
        informationSubmissionService.findAllForNegotiation(entity.getNegotiationId());
    List<Link> links = addWebLinks(entity);
    return EntityModel.of(entity).add(links);
  }

  private @NonNull List<Link> addWebLinks(@NonNull ResourceWithStatusDTO entity) {
    List<Link> links = new ArrayList<>();
    links.add(
        WebMvcLinkBuilder.linkTo(methodOn(ResourceController.class).getResourceById(entity.getId()))
            .withSelfRel());
    links.add(linkTo(ResourceController.class).withRel("resources"));
    addLifecycleLink(entity, links);
    addSubmissionLinks(entity, links);
    addRequirementLinks(entity, links);
    return links;
  }

  @Override
  public @NonNull CollectionModel<EntityModel<ResourceWithStatusDTO>> toCollectionModel(
      @NonNull Iterable<? extends ResourceWithStatusDTO> entities) {
    return RepresentationModelAssembler.super
        .toCollectionModel(entities)
        .add(WebMvcLinkBuilder.linkTo(ResourceController.class).withRel("resources"));
  }

  public @NonNull CollectionModel<EntityModel<ResourceWithStatusDTO>>
      toCollectionModelWithAdminLinks(
          @NonNull Iterable<? extends ResourceWithStatusDTO> entities, String negotiationId) {
    return toCollectionModel(entities)
        .add(
            linkTo(
                    WebMvcLinkBuilder.methodOn(NegotiationController.class)
                        .updateResources(negotiationId, null))
                .withRel("add_resources"));
  }

  private void addSubmissionLinks(@NonNull ResourceWithStatusDTO entity, List<Link> links) {
    try {
      for (SubmittedInformationDTO info : submittedInformationCache) {
        addSubmissionLink(entity, links, info);
      }
    } catch (Exception e) {
      log.error("Could not attach submission links: " + e.getMessage());
    }
  }

  private static void addSubmissionLink(
      @NonNull ResourceWithStatusDTO entity, List<Link> links, SubmittedInformationDTO info) {
    if (info.getResourceId().equals(entity.getId())) {
      String name =
          requirementsCache.stream()
              .filter(dto -> dto.getId().equals(info.getRequirementId()))
              .findFirst()
              .get()
              .getRequiredAccessForm()
              .getName();
      links.add(
          linkTo(methodOn(InformationSubmissionController.class).getInfoSubmission(info.getId()))
              .withRel("submission-%s".formatted(info.getId()))
              .withTitle("Submitted Information")
              .withName(name));
    }
  }

  /**
   * A Requirement Hint for every requirement with no submission on file whose Event the caller
   * would be offered once every requirement is met. It does not depend on the Event's own lifecycle
   * link, which an unmet requirement can leave out.
   */
  private void addRequirementLinks(@NonNull ResourceWithStatusDTO entity, List<Link> links) {
    try {
      Set<String> eventsOnceRequirementsAreMet =
          resourceLifecycleService.getPossibleEventsIfRequirementsMet(
              entity.getNegotiationId(), entity.getSourceId());
      for (InformationRequirementDTO dto : requirementsCache) {
        addRequirementLink(links, entity.getId(), dto, eventsOnceRequirementsAreMet);
      }
    } catch (Exception e) {
      log.error("Could not attach requirement links: " + e.getMessage());
    }
  }

  private void addRequirementLink(
      List<Link> links,
      Long resourceId,
      InformationRequirementDTO dto,
      Set<String> eventsOnceRequirementsAreMet) {
    if (submittedInformationCache.stream()
            .noneMatch(
                i ->
                    i.getResourceId().equals(resourceId)
                        && i.getRequirementId().equals(dto.getId()))
        && eventsOnceRequirementsAreMet.contains(dto.getForResourceEvent())) {
      links.add(
          linkTo(methodOn(InformationRequirementController.class).findRequirementById(dto.getId()))
              .withRel("requirement-%s".formatted(dto.getId()))
              .withTitle(dto.getRequiredAccessForm().getName())
              .withName(dto.getForResourceEvent().toString() + " requirement"));
    }
  }

  private void addLifecycleLink(@NonNull ResourceWithStatusDTO entity, List<Link> links) {
    try {
      Set<String> events =
          resourceLifecycleService.getPossibleEvents(
              entity.getNegotiationId(), entity.getSourceId());
      LifecycleDescriptions.PinnedVersion pinned =
          lifecycleDescriptions.pinnedVersion(
              LifecycleRef.resource(entity.getNegotiationId(), entity.getSourceId()));
      for (String event : events) {
        addLifecycleEventLink(entity, pinned, event, links);
      }
    } catch (Exception e) {
      log.error("Could not attach lifecycle links: " + e.getMessage());
    }
  }

  /** The label comes from the Definition Version the link is pinned to, which offered the Event. */
  private void addLifecycleEventLink(
      @NonNull ResourceWithStatusDTO entity,
      LifecycleDescriptions.PinnedVersion pinned,
      String event,
      List<Link> links) {
    String label =
        pinned
            .event(event)
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        "The pinned Definition Version offered Event %s but declares none"
                            .formatted(event)))
            .label();
    links.add(
        linkTo(
                methodOn(NegotiationController.class)
                    .sendEventForNegotiationResource(
                        entity.getNegotiationId(), entity.getSourceId(), event))
            .withRel(event)
            .withTitle("Next Lifecycle event")
            .withName(label));
  }
}
