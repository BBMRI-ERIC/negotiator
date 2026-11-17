package eu.bbmri_eric.negotiator.lifecycle.firing;

import eu.bbmri_eric.negotiator.info_requirement.InformationRequirementRepository;
import eu.bbmri_eric.negotiator.info_submission.InformationSubmissionRepository;
import eu.bbmri_eric.negotiator.lifecycle.evaluation.InformationRequirementSatisfaction;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import eu.bbmri_eric.negotiator.lifecycle.graph.GuardVerdict;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * The Information Requirement Built-in Stage: a Requirement on the Event is satisfied once any
 * submission exists for the Resource and Negotiation.
 *
 * <p>It lives in the firing package because it reads two repositories, and {@code
 * EvaluatorPurityGuardTest} bans repositories from {@code graph} and {@code evaluation}.
 *
 * <p>The rule has two steps. If no Requirement names the Event, the Event is not gated. If one
 * does, any submission for the Resource and Negotiation pair satisfies it, whichever Requirement it
 * was made against and whoever made it.
 *
 * <p>A Negotiation-scope context always passes. A Requirement names its Event only by name, so one
 * naming a Negotiation Event must not start gating the Negotiation.
 */
@Component
@RequiredArgsConstructor
class SubmissionExistsSatisfaction implements InformationRequirementSatisfaction {

  /** Stable key for the one refusal this stage can produce. */
  static final String NOT_SATISFIED = "INFORMATION_REQUIREMENT_NOT_SATISFIED";

  private final InformationRequirementRepository requirements;
  private final InformationSubmissionRepository submissions;

  @Override
  public GuardVerdict check(String event, EvaluationContext context) {
    String resourceId = context.subject().resourceId();
    if (resourceId == null || !requirements.existsByForEvent(event)) {
      return GuardVerdict.pass();
    }
    if (submissions.existsByResource_SourceIdAndNegotiation_Id(
        resourceId, context.subject().negotiationId())) {
      return GuardVerdict.pass();
    }
    return GuardVerdict.fail(
        NOT_SATISFIED,
        Map.of(
            "event", event,
            "negotiationId", context.subject().negotiationId(),
            "resourceId", resourceId));
  }
}
