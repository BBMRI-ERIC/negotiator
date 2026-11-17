package eu.bbmri_eric.negotiator.negotiation;

import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.common.exceptions.ForbiddenRequestException;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences.NamedState;
import eu.bbmri_eric.negotiator.lifecycle.WellKnownResourceStates;
import eu.bbmri_eric.negotiator.negotiation.dto.NegotiationTimelineEventDTO;
import jakarta.transaction.Transactional;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;

@Service
public class NegotiationTimelineImpl implements NegotiationTimeline {
  private final NegotiationService negotiationService;
  private final NegotiationRepository negotiationRepository;
  private final LifecycleReferences lifecycleReferences;

  public NegotiationTimelineImpl(
      NegotiationService negotiationService,
      NegotiationRepository negotiationRepository,
      LifecycleReferences lifecycleReferences) {
    this.negotiationService = negotiationService;
    this.negotiationRepository = negotiationRepository;
    this.lifecycleReferences = lifecycleReferences;
  }

  @Override
  @Transactional
  public List<NegotiationTimelineEventDTO> getTimelineEvents(String negotiationId) {
    if (!negotiationService.isAuthorizedForNegotiation(negotiationId)) {
      throw new ForbiddenRequestException("You are not authorized to view this Negotiation.");
    }

    Negotiation negotiation =
        negotiationRepository
            .findById(negotiationId)
            .orElseThrow(() -> new EntityNotFoundException(negotiationId));
    Stream<TimelineEntry> resourceRecords =
        negotiation.getNegotiationResourceLifecycleRecords().stream()
            .filter(Objects::nonNull)
            .map(this::entryFor)
            .filter(TimelineEntry::isNotWrittenBySpawn);
    Stream<TimelineEntry> negotiationRecords =
        negotiation.getLifecycleHistory().stream().filter(Objects::nonNull).map(this::entryFor);
    return Stream.concat(resourceRecords, negotiationRecords)
        .map(TimelineEntry::toDto)
        .sorted(Comparator.comparing(NegotiationTimelineEventDTO::getTimestamp))
        .toList();
  }

  /** A Record reads its State's name and label through the Lifecycle, as they are now. */
  private TimelineEntry entryFor(NegotiationTimelineEvent record) {
    return new TimelineEntry(record, lifecycleReferences.state(record.getStateId()));
  }

  private record TimelineEntry(NegotiationTimelineEvent record, NamedState state) {

    /**
     * The two Resource States Spawn writes are left out of the timeline: they record that a
     * representative was looked for, not that anybody acted.
     */
    boolean isNotWrittenBySpawn() {
      return !WellKnownResourceStates.REPRESENTATIVE_CONTACTED.equals(state.name())
          && !WellKnownResourceStates.REPRESENTATIVE_UNREACHABLE.equals(state.name());
    }

    NegotiationTimelineEventDTO toDto() {
      return new NegotiationTimelineEventDTO(
          record.getTriggeredBy(), record.getText(state.label()), record.getTimestamp());
    }
  }
}
