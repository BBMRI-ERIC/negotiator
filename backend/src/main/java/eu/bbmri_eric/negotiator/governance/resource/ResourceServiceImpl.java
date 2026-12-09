package eu.bbmri_eric.negotiator.governance.resource;

import eu.bbmri_eric.negotiator.common.AuthenticatedUserContext;
import eu.bbmri_eric.negotiator.common.FilterDTO;
import eu.bbmri_eric.negotiator.common.exceptions.ConflictStatusException;
import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.common.exceptions.ForbiddenRequestException;
import eu.bbmri_eric.negotiator.discovery.DiscoveryService;
import eu.bbmri_eric.negotiator.discovery.DiscoveryServiceRepository;
import eu.bbmri_eric.negotiator.discovery.synchronization.DiscoveryServiceNotFoundException;
import eu.bbmri_eric.negotiator.form.AccessForm;
import eu.bbmri_eric.negotiator.form.AccessFormNotFoundException;
import eu.bbmri_eric.negotiator.form.repository.AccessFormRepository;
import eu.bbmri_eric.negotiator.governance.network.Network;
import eu.bbmri_eric.negotiator.governance.network.NetworkRepository;
import eu.bbmri_eric.negotiator.governance.organization.Organization;
import eu.bbmri_eric.negotiator.governance.organization.OrganizationRepository;
import eu.bbmri_eric.negotiator.governance.resource.dto.ResourceCreateDTO;
import eu.bbmri_eric.negotiator.governance.resource.dto.ResourceResponseModel;
import eu.bbmri_eric.negotiator.governance.resource.dto.ResourceUpdateDTO;
import eu.bbmri_eric.negotiator.governance.resource.dto.ResourceWithOrgDTO;
import eu.bbmri_eric.negotiator.governance.resource.dto.ResourceWithStatusDTO;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences;
import eu.bbmri_eric.negotiator.lifecycle.WellKnownNegotiationStates;
import eu.bbmri_eric.negotiator.lifecycle.WellKnownResourceEvents;
import eu.bbmri_eric.negotiator.lifecycle.WellKnownResourceStates;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationAccessManager;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.negotiation.NewResourcesAddedEvent;
import eu.bbmri_eric.negotiator.negotiation.dto.UpdateResourcesDTO;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.ResourceStateChangeEvent;
import eu.bbmri_eric.negotiator.user.Person;
import eu.bbmri_eric.negotiator.user.PersonRepository;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.NonNull;
import lombok.extern.apachecommons.CommonsLog;
import org.modelmapper.ModelMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

@Service
@CommonsLog
public class ResourceServiceImpl implements ResourceService {

  private final NetworkRepository networkRepository;
  private final ResourceRepository repository;
  private final PersonRepository personRepository;
  private final NegotiationRepository negotiationRepository;
  private final ModelMapper modelMapper;
  private final ApplicationEventPublisher applicationEventPublisher;
  private final AccessFormRepository accessFormRepository;
  private final DiscoveryServiceRepository discoveryServiceRepository;
  private final OrganizationRepository organizationRepository;
  private final NegotiationAccessManager negotiationAccessManager;
  private final LifecycleReferences lifecycleReferences;

  private static final long DEFAULT_ACCESS_FORM_ID = 1L;

  public ResourceServiceImpl(
      NetworkRepository networkRepository,
      ResourceRepository repository,
      PersonRepository personRepository,
      NegotiationRepository negotiationRepository,
      ModelMapper modelMapper,
      ApplicationEventPublisher applicationEventPublisher,
      AccessFormRepository accessFormRepository,
      DiscoveryServiceRepository discoveryServiceRepository,
      OrganizationRepository organizationRepository,
      NegotiationAccessManager negotiationAccessManager,
      LifecycleReferences lifecycleReferences) {
    this.networkRepository = networkRepository;
    this.repository = repository;
    this.personRepository = personRepository;
    this.negotiationRepository = negotiationRepository;
    this.modelMapper = modelMapper;
    this.applicationEventPublisher = applicationEventPublisher;
    this.accessFormRepository = accessFormRepository;
    this.discoveryServiceRepository = discoveryServiceRepository;
    this.organizationRepository = organizationRepository;
    this.negotiationAccessManager = negotiationAccessManager;
    this.lifecycleReferences = lifecycleReferences;
  }

  private static boolean isStateMachineInitialized(String state) {
    return !WellKnownResourceStates.SUBMITTED.equals(state);
  }

  private static boolean isUninitialized(String state, String before) {
    return WellKnownResourceStates.SUBMITTED.equals(state) && before == null;
  }

  private static Set<Resource> addAnyNewResourcesToNegotiation(
      Set<Resource> resourcesToUpdate, Negotiation negotiation) {
    Set<Resource> added = new HashSet<>(resourcesToUpdate);
    added.removeAll(negotiation.getResources());
    if (!added.isEmpty()) {
      if (!AuthenticatedUserContext.isCurrentlyAuthenticatedUserAdmin()
          && !(negotiation
                  .getCreatedBy()
                  .getId()
                  .equals(AuthenticatedUserContext.getCurrentlyAuthenticatedUserInternalId())
              && negotiation.getCurrentState().equals(WellKnownNegotiationStates.DRAFT))) {
        throw new ForbiddenRequestException("You are not allowed to perform this action");
      }

      negotiation.addResources(resourcesToUpdate);
    }
    return added;
  }

  private static boolean isRunning(Negotiation negotiation) {
    String state = negotiation.getCurrentState();
    return state.equals(WellKnownNegotiationStates.IN_PROGRESS)
        || state.equals(WellKnownNegotiationStates.PAUSED);
  }

  /**
   * Pins each newly linked Resource of a running Negotiation to the active Resource version, so a
   * State written onto it in the same request references its own Definition Version and Feedback
   * counts it as started. Resolves only when something needs a pin.
   */
  private void pinTheNewLinks(Negotiation negotiation, Set<Resource> added) {
    if (added.isEmpty() || !isRunning(negotiation)) {
      return;
    }
    long version = lifecycleReferences.pinForNewResourceLink();
    added.forEach(resource -> negotiation.pinResource(resource.getSourceId(), version));
  }

  @Override
  public ResourceResponseModel findById(Long id) {
    return modelMapper.map(
        repository.findById(id).orElseThrow(() -> new EntityNotFoundException(id)),
        ResourceWithOrgDTO.class);
  }

  @Override
  public Iterable<ResourceResponseModel> findAll(FilterDTO filters) {
    Specification<Resource> spec = ResourceSpecificationBuilder.build(filters);
    Pageable pageable = PageRequest.of(filters.getPage(), filters.getSize());
    return repository
        .findAll(spec, pageable)
        .map(resource -> modelMapper.map(resource, ResourceWithOrgDTO.class));
  }

  @Override
  public Iterable<ResourceResponseModel> findAllForNetwork(Pageable pageable, Long networkId) {

    Network network =
        networkRepository
            .findById(networkId)
            .orElseThrow(() -> new EntityNotFoundException(networkId));
    return repository
        .findAllByNetworksContains(network, pageable)
        .map(resource -> modelMapper.map(resource, ResourceResponseModel.class));
  }

  @Override
  @Transactional
  public List<ResourceWithStatusDTO> findAllInNegotiation(String negotiationId) {
    if (!negotiationRepository.existsById(negotiationId)) {
      throw new EntityNotFoundException(negotiationId);
    }
    Long userId = AuthenticatedUserContext.getCurrentlyAuthenticatedUserInternalId();
    negotiationAccessManager.verifyReadAccessForNegotiation(negotiationId, userId);
    List<ResourceViewDTO> resourceViewDTOS = repository.findByNegotiation(negotiationId);
    return resourceViewDTOS.stream()
        .map(resourceViewDTO -> modelMapper.map(resourceViewDTO, ResourceWithStatusDTO.class))
        .toList();
  }

  @Override
  @Transactional
  public List<ResourceWithStatusDTO> updateResourcesInANegotiation(
      String negotiationId, UpdateResourcesDTO updateResourcesDTO) {
    Negotiation negotiation = fetchNegotiationFromDB(negotiationId);
    Set<Resource> resourcesToUpdate = fetchResourcesFromDB(updateResourcesDTO.getResourceIds());
    Set<Resource> added = addAnyNewResourcesToNegotiation(resourcesToUpdate, negotiation);
    pinTheNewLinks(negotiation, added);
    if (!negotiation.getCurrentState().equals(WellKnownNegotiationStates.DRAFT)) {
      setStatusForUpdatedResources(negotiation, resourcesToUpdate, updateResourcesDTO.getState());
    }
    negotiationRepository.saveAndFlush(negotiation);
    if (negotiation.getCurrentState().equals(WellKnownNegotiationStates.IN_PROGRESS)) {
      applicationEventPublisher.publishEvent(new NewResourcesAddedEvent(this, negotiation.getId()));
    }
    return getResourceWithStatusDTOS(negotiationId);
  }

  private void setStatusForUpdatedResources(
      Negotiation negotiation, Set<Resource> resourcesToUpdate, String state) {
    verifyAuthForStatusUpdate(resourcesToUpdate);
    if (isStateMachineInitialized(state)) {
      refuseAnOverrideOnAnUnpinnedLink(negotiation, resourcesToUpdate);
    }
    resourcesToUpdate.forEach(resource -> updateResourceStatus(negotiation, state, resource));
  }

  /**
   * Writes the requested State onto one link. A link with no State and a request without an
   * Override gets {@code SUBMITTED}, but only once it is pinned: a link holds a State only once its
   * Resource Lifecycle has started, so one added before approval stays without a State and Spawn
   * starts it with the others.
   */
  private void updateResourceStatus(Negotiation negotiation, String state, Resource resource) {
    String before = negotiation.getCurrentStateForResource(resource.getSourceId());
    if (isUninitialized(state, before)) {
      if (isPinned(negotiation, resource)) {
        negotiation.setStateForResource(resource.getSourceId(), state, lifecycleReferences);
      }
    } else if (isStateMachineInitialized(state)) {
      negotiation.setStateForResource(resource.getSourceId(), state, lifecycleReferences);
      applicationEventPublisher.publishEvent(
          new ResourceStateChangeEvent(
              this,
              negotiation.getId(),
              resource.getSourceId(),
              before,
              state,
              WellKnownResourceEvents.OVERRIDE));
    }
  }

  /**
   * A link holds a State only once it has a Definition Version Pin, so an Override waits until the
   * Resource Lifecycle has started: at approval, or at link time on a running Negotiation. Checked
   * for every Resource before any is written, so a refused request publishes nothing.
   */
  private static void refuseAnOverrideOnAnUnpinnedLink(
      Negotiation negotiation, Set<Resource> resourcesToUpdate) {
    List<String> unpinned =
        resourcesToUpdate.stream()
            .map(Resource::getSourceId)
            .filter(sourceId -> !isPinned(negotiation, sourceId))
            .sorted()
            .toList();
    if (!unpinned.isEmpty()) {
      throw new ConflictStatusException(
          "The state of %s cannot be set before the lifecycle of the resource has started."
                  .formatted(String.join(", ", unpinned))
              + " The negotiation must be approved first.");
    }
  }

  private static boolean isPinned(Negotiation negotiation, Resource resource) {
    return isPinned(negotiation, resource.getSourceId());
  }

  private static boolean isPinned(Negotiation negotiation, String sourceId) {
    return negotiation.getLifecycleDefinitionIdForResource(sourceId) != null;
  }

  private void verifyAuthForStatusUpdate(Set<Resource> resourcesToUpdate) {
    Long userId = AuthenticatedUserContext.getCurrentlyAuthenticatedUserInternalId();
    Person representative =
        personRepository.findById(userId).orElseThrow(() -> new EntityNotFoundException(userId));
    if (!AuthenticatedUserContext.isCurrentlyAuthenticatedUserAdmin()
        && !representative.getResources().containsAll(resourcesToUpdate)) {
      throw new ForbiddenRequestException("You do not have permission to update these resources");
    }
  }

  @Override
  @Transactional
  public ResourceResponseModel updateResourceById(Long id, ResourceUpdateDTO updateDTO) {
    Resource resource = repository.findById(id).orElseThrow(() -> new EntityNotFoundException(id));
    Organization newOrganization = resolveNewOrganization(resource, updateDTO.getOrganizationId());
    modelMapper.getConfiguration().setSkipNullEnabled(true);
    modelMapper.map(updateDTO, resource);
    if (newOrganization != null) {
      log.info(
          "Moving resource %s from organization %s to organization %s"
              .formatted(
                  resource.getSourceId(),
                  resource.getOrganization().getExternalId(),
                  newOrganization.getExternalId()));
      resource.setOrganization(newOrganization);
    }
    resource = repository.saveAndFlush(resource);
    return modelMapper.map(resource, ResourceWithOrgDTO.class);
  }

  /**
   * Returns the Organization the resource has to be moved to, or null if no change is requested.
   */
  private Organization resolveNewOrganization(Resource resource, Long organizationId) {
    if (organizationId == null || organizationId.equals(resource.getOrganization().getId())) {
      return null;
    }
    return organizationRepository
        .findById(organizationId)
        .orElseThrow(() -> new EntityNotFoundException(organizationId));
  }

  @Override
  @Transactional
  public List<ResourceResponseModel> addResources(List<ResourceCreateDTO> resourcesCreateDTO) {
    ArrayList<Resource> resources = new ArrayList<>();
    for (ResourceCreateDTO resDTO : resourcesCreateDTO) {
      DiscoveryService discoveryService =
          discoveryServiceRepository
              .findById(resDTO.getDiscoveryServiceId())
              .orElseThrow(
                  () -> new DiscoveryServiceNotFoundException(resDTO.getDiscoveryServiceId()));
      AccessForm accessForm = getAccessForm(resDTO.getAccessFormId(), resDTO.getOrganizationId());
      Organization organization =
          organizationRepository
              .findById(resDTO.getOrganizationId())
              .orElseThrow(() -> new EntityNotFoundException(resDTO.getOrganizationId()));
      Resource res = modelMapper.map(resDTO, Resource.class);
      res.setOrganization(organization);
      res.setAccessForm(accessForm);
      res.setDiscoveryService(discoveryService);
      resources.add(res);
    }
    List<Resource> savedResources = repository.saveAll(resources);
    return savedResources.stream()
        .map(resource -> modelMapper.map(resource, ResourceResponseModel.class))
        .toList();
  }

  private @NonNull List<ResourceWithStatusDTO> getResourceWithStatusDTOS(String negotiationId) {
    List<ResourceViewDTO> resourceViewDTOS = repository.findByNegotiation(negotiationId);
    log.debug(
        "Negotiation %s now has %s resources after modification"
            .formatted(negotiationId, resourceViewDTOS.size()));
    return resourceViewDTOS.stream()
        .map(resourceViewDTO -> modelMapper.map(resourceViewDTO, ResourceWithStatusDTO.class))
        .toList();
  }

  private @NonNull Set<Resource> fetchResourcesFromDB(List<Long> resourceIds) {
    return new HashSet<>(repository.findAllById(resourceIds));
  }

  private Negotiation fetchNegotiationFromDB(String negotiationId) {
    return negotiationRepository
        .findById(negotiationId)
        .orElseThrow(() -> new EntityNotFoundException(negotiationId));
  }

  private AccessForm getAccessForm(Long accessFormId, Long organizationId) {
    if (accessFormId == null) {
      return accessFormRepository
          .findFirstMostCommonAccessFormByOrganization(organizationId)
          .orElseGet(
              () ->
                  accessFormRepository
                      .findById(DEFAULT_ACCESS_FORM_ID)
                      .orElseThrow(() -> new AccessFormNotFoundException(DEFAULT_ACCESS_FORM_ID)));
    }
    return accessFormRepository
        .findById(accessFormId)
        .orElseThrow(() -> new AccessFormNotFoundException(accessFormId));
  }
}
