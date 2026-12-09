package eu.bbmri_eric.negotiator.negotiation.state_machine.resource;

import eu.bbmri_eric.negotiator.governance.resource.dto.ResourceEventMetadataDto;
import eu.bbmri_eric.negotiator.governance.resource.dto.ResourceStateMetadataDto;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions.StateDescription;
import eu.bbmri_eric.negotiator.negotiation.mappers.ResourceEventAssembler;
import eu.bbmri_eric.negotiator.negotiation.mappers.ResourceStateAssembler;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.extern.apachecommons.CommonsLog;
import org.modelmapper.ModelMapper;
import org.springframework.hateoas.CollectionModel;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.MediaTypes;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(value = "/v3", produces = MediaTypes.HAL_JSON_VALUE)
@CommonsLog
@Tag(name = "Resource Lifecycle", description = "Information about the lifecycle of Resources")
public class ResourceLifecycleController {
  private final ModelMapper modelMapper;
  private final ResourceStateAssembler assembler;
  private final ResourceEventAssembler resourceEventAssembler;
  private final ResourceLifecycleService resourceLifecycleService;
  private final LifecycleDescriptions lifecycleDescriptions;

  public ResourceLifecycleController(
      ModelMapper modelMapper,
      ResourceStateAssembler assembler,
      ResourceEventAssembler resourceEventAssembler,
      ResourceLifecycleService resourceLifecycleService,
      LifecycleDescriptions lifecycleDescriptions) {
    this.modelMapper = modelMapper;
    this.assembler = assembler;
    this.resourceEventAssembler = resourceEventAssembler;
    this.resourceLifecycleService = resourceLifecycleService;
    this.lifecycleDescriptions = lifecycleDescriptions;
  }

  /**
   * Every State of the Resource Lifecycle new work runs, Legacy States included, lowest Progress
   * Order first. The endpoint names no Lifecycle, so there is no pin to read through: it describes
   * the active version of the Global Default Family. A Lifecycle in flight reads its own labels
   * through its pin elsewhere.
   */
  @GetMapping(value = "/resource-lifecycle/states")
  @Operation(summary = "Retrieve metadata about all possible resource states")
  public CollectionModel<EntityModel<ResourceStateMetadataDto>> getAllStates() {
    return assembler.toCollectionModel(
        lifecycleDescriptions.activeResourceDefinition().states().stream()
            .map(ResourceLifecycleController::metadataOf)
            .toList());
  }

  /** One State of the same version, by its exact name. An unknown name is a 400. */
  @GetMapping(value = "/resource-lifecycle/states/{state}")
  @Operation(summary = "Retrieve metadata about all a specific resource state")
  public EntityModel<ResourceStateMetadataDto> getState(@Valid @PathVariable String state) {
    return assembler.toModel(
        lifecycleDescriptions
            .activeResourceDefinition()
            .state(state)
            .map(ResourceLifecycleController::metadataOf)
            .orElseThrow(() -> new IllegalArgumentException("Unknown Resource State: " + state)));
  }

  private static ResourceStateMetadataDto metadataOf(StateDescription state) {
    return new ResourceStateMetadataDto(
        state.name(), state.progressOrder(), state.label(), state.description());
  }

  @GetMapping(value = "/resource-lifecycle/events")
  @Operation(summary = "Retrieve metadata about all possible resource events")
  public CollectionModel<EntityModel<ResourceEventMetadataDto>> getAllEvents() {
    return resourceEventAssembler.toCollectionModel(
        Arrays.stream(NegotiationResourceEvent.class.getEnumConstants())
            .map(resourceEvent -> modelMapper.map(resourceEvent, ResourceEventMetadataDto.class))
            .collect(Collectors.toSet()));
  }

  @GetMapping(value = "/resource-lifecycle/events/{event}")
  @Operation(summary = "Retrieve metadata about all a specific resource event")
  public EntityModel<ResourceEventMetadataDto> getEvent(@Valid @PathVariable String event) {
    return resourceEventAssembler.toModel(
        modelMapper.map(eventNamed(event), ResourceEventMetadataDto.class));
  }

  /** Upper-cases the Event named in the path and refuses an unknown name with an empty 400. */
  private static NegotiationResourceEvent eventNamed(String event) {
    try {
      return NegotiationResourceEvent.valueOf(event.toUpperCase());
    } catch (IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
  }

  @GetMapping(value = "/resource-lifecycle")
  @Operation(summary = "Retrieve a state machine diagram with all states and transitions")
  public EntityModel<Map<String, Object>> getStateMachineDiagram() {
    return EntityModel.of(resourceLifecycleService.getStateMachineDiagram());
  }
}
