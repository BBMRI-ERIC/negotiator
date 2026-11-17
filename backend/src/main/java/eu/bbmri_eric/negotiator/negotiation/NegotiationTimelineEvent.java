package eu.bbmri_eric.negotiator.negotiation;

import java.time.LocalDateTime;

/** A Lifecycle Record as the timeline shows it. */
public interface NegotiationTimelineEvent {
  String getTriggeredBy();

  /** The row id of the State the Record reached. */
  Long getStateId();

  /**
   * The text shown for this Record.
   *
   * @param stateLabel the label of the State reached
   */
  String getText(String stateLabel);

  LocalDateTime getTimestamp();
}
