package eu.bbmri_eric.negotiator.negotiation.state_machine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import eu.bbmri_eric.negotiator.common.exceptions.ForbiddenRequestException;
import eu.bbmri_eric.negotiator.common.exceptions.LifecycleConflictException;
import eu.bbmri_eric.negotiator.common.exceptions.LifecycleProblemType;
import eu.bbmri_eric.negotiator.lifecycle.FailureCategory;
import eu.bbmri_eric.negotiator.lifecycle.FiringOutcome;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * A refused move answers what master answered for the same refusal: 403 for missing Required
 * Authority, 409 with a problem type for the rest, and master's sentences word for word. The
 * expected sentences are the ones master's two lifecycle services build, written out here as
 * literals.
 */
class LifecycleRefusalsTest {

  private static final String NEGOTIATION = "negotiation-1";
  private static final String RESOURCE = "biobank:1:collection:1";
  private static final LifecycleRef NEGOTIATION_LIFECYCLE = LifecycleRef.negotiation(NEGOTIATION);
  private static final LifecycleRef RESOURCE_LIFECYCLE =
      LifecycleRef.resource(NEGOTIATION, RESOURCE);

  private final NegotiationRepository negotiations = mock(NegotiationRepository.class);
  private final LifecycleRefusals refusals =
      new LifecycleRefusals(new EnumBackedLifecycleCatalog(), negotiations);

  @Test
  @DisplayName("missing Required Authority on a Negotiation answers master's 403")
  void negotiationAuthorization_isForbidden() {
    RuntimeException answer =
        refusals.exceptionFor(
            NEGOTIATION_LIFECYCLE,
            "APPROVE",
            refused(
                FailureCategory.AUTHORIZATION,
                "REQUIRED_AUTHORITY_NOT_HELD",
                Map.of("requiredAuthority", List.of("IS_ADMIN"))));

    assertThat(answer)
        .isExactlyInstanceOf(ForbiddenRequestException.class)
        .hasMessage("You are not allowed to approve the Negotiation");
  }

  @Test
  @DisplayName("missing Required Authority on a Resource answers master's 403")
  void resourceAuthorization_isForbidden() {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "CONTACT",
            refused(
                FailureCategory.AUTHORIZATION,
                "REQUIRED_AUTHORITY_NOT_HELD",
                Map.of("requiredAuthority", List.of("IS_ADMIN"))));

    assertThat(answer)
        .isExactlyInstanceOf(ForbiddenRequestException.class)
        .hasMessage("You are not allowed to contact for this Resource");
  }

  @Test
  @DisplayName("no Transition from a Negotiation's State answers master's no-transition 409")
  void negotiationNoTransition_isAConflict() {
    RuntimeException answer =
        refusals.exceptionFor(
            NEGOTIATION_LIFECYCLE,
            "PAUSE",
            refused(
                FailureCategory.NO_TRANSITION,
                "NO_TRANSITION_FOR_EVENT",
                Map.of("event", "PAUSE", "fromState", "SUBMITTED")));

    assertConflict(
        answer,
        LifecycleProblemType.NO_TRANSITION,
        "The Negotiation is Under review, and no Transition leaves that State on Pause.");
  }

  @Test
  @DisplayName("no Transition from a Resource's State answers master's no-transition 409")
  void resourceNoTransition_isAConflict() {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "GRANT_ACCESS_TO_RESOURCE",
            refused(
                FailureCategory.NO_TRANSITION,
                "NO_TRANSITION_FOR_EVENT",
                Map.of("event", "GRANT_ACCESS_TO_RESOURCE", "fromState", "SUBMITTED")));

    assertConflict(
        answer,
        LifecycleProblemType.NO_TRANSITION,
        "The Resource is Submitted, and no Transition leaves that State on Grant Access to"
            + " Resource.");
  }

  /**
   * {@code RETURN_FOR_RESUBMISSION} sat on no Transition under Spring Statemachine, so the v1
   * definition does not declare it. Master still answered the same no-transition 409 for it. The
   * refusal names no State, so the State is read for the sentence.
   */
  @Test
  @DisplayName("an Event the definition does not declare answers the same 409 at a Resource")
  void resourceUnknownEvent_isTheSameConflict() {
    when(negotiations.findNegotiationResourceStateById(NEGOTIATION, RESOURCE))
        .thenReturn(Optional.of("SUBMITTED"));

    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "RETURN_FOR_RESUBMISSION",
            refused(
                FailureCategory.NO_TRANSITION,
                "UNKNOWN_EVENT",
                Map.of("event", "RETURN_FOR_RESUBMISSION", "definitionVersionId", 2L)));

    assertConflict(
        answer,
        LifecycleProblemType.NO_TRANSITION,
        "The Resource is Submitted, and no Transition leaves that State on Return for"
            + " Resubmission.");
  }

  @Test
  @DisplayName("an Event the definition does not declare answers the same 409 at a Negotiation")
  void negotiationUnknownEvent_isTheSameConflict() {
    when(negotiations.findNegotiationStateById(NEGOTIATION)).thenReturn(Optional.of("IN_PROGRESS"));

    RuntimeException answer =
        refusals.exceptionFor(
            NEGOTIATION_LIFECYCLE,
            "START",
            refused(
                FailureCategory.NO_TRANSITION,
                "UNKNOWN_EVENT",
                Map.of("event", "START", "definitionVersionId", 1L)));

    assertConflict(
        answer,
        LifecycleProblemType.NO_TRANSITION,
        "The Negotiation is In Progress, and no Transition leaves that State on Start.");
  }

  @Test
  @DisplayName("an unmet Information Requirement answers master's 409")
  void unmetRequirement_isAConflict() {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "CONTACT",
            refused(
                FailureCategory.UNMET_REQUIREMENT,
                "INFORMATION_REQUIREMENT_NOT_SATISFIED",
                Map.of("event", "CONTACT", "negotiationId", NEGOTIATION, "resourceId", RESOURCE)));

    assertConflict(
        answer,
        LifecycleProblemType.UNMET_REQUIREMENT,
        "Contact cannot fire for this Resource until its Information Requirement form is"
            + " submitted.");
  }

  @Test
  @DisplayName("a parent Negotiation in the wrong State answers master's 409")
  void parentNotInProgress_isAConflict() {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "CONTACT",
            refused(
                FailureCategory.DOMAIN_STATE_CONFLICT,
                "PARENT_NEGOTIATION_NOT_IN_PROGRESS",
                Map.of(
                    "parentNegotiationState",
                    "PAUSED",
                    "requiredParentState",
                    List.of("IN_PROGRESS"),
                    "guard",
                    "NEGOTIATION_APPROVED")));

    assertConflict(
        answer,
        LifecycleProblemType.DOMAIN_STATE_CONFLICT,
        "Contact cannot fire while the Negotiation is Paused, only while it is In Progress.");
  }

  @Test
  @DisplayName("a Guard that admits several parent States names each of them")
  void parentNotInAnyAdmittedState_namesEachState() {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "CONTACT",
            refused(
                FailureCategory.DOMAIN_STATE_CONFLICT,
                "PARENT_NEGOTIATION_NOT_IN_PROGRESS",
                Map.of(
                    "parentNegotiationState",
                    "SUBMITTED",
                    "requiredParentState",
                    List.of("IN_PROGRESS", "PAUSED"),
                    "guard",
                    "NEGOTIATION_APPROVED")));

    assertConflict(
        answer,
        LifecycleProblemType.DOMAIN_STATE_CONFLICT,
        "Contact cannot fire while the Negotiation is Under review, only while it is In Progress"
            + " or Paused.");
  }

  /**
   * A reason code with no sentence of its own, such as the Terminal Aggregation Guard's, which only
   * the system can meet today. The sentence must not leak the reason code, the Guard or any id.
   */
  @Test
  @DisplayName("a Guard refusal without its own sentence answers a fixed sentence")
  void otherGuardRefusal_answersAFixedSentence() {
    RuntimeException answer =
        refusals.exceptionFor(
            NEGOTIATION_LIFECYCLE,
            "AUTO_CONCLUDE",
            refused(
                FailureCategory.DOMAIN_STATE_CONFLICT,
                "RESOURCES_STILL_RUNNING",
                Map.of(
                    "unfinishedResourceIds", List.of(RESOURCE), "guard", "TERMINAL_AGGREGATION")));

    assertConflict(
        answer,
        LifecycleProblemType.DOMAIN_STATE_CONFLICT,
        "This Event cannot fire in the current state of the Negotiation.");
  }

  @ParameterizedTest
  @EnumSource(FailureCategory.class)
  @DisplayName("an unknown reason code answers its category's status with a fixed sentence")
  void unknownReasonCode_answersTheCategoryWithAFixedSentence(FailureCategory category) {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "CONTACT",
            refused(category, "SOME_FUTURE_REASON", Map.of("resourceId", RESOURCE)));

    if (category == FailureCategory.AUTHORIZATION) {
      assertThat(answer).isExactlyInstanceOf(ForbiddenRequestException.class);
    } else {
      assertThat(answer).isExactlyInstanceOf(LifecycleConflictException.class);
      assertThat(((LifecycleConflictException) answer).getType().name()).isEqualTo(category.name());
    }
    assertThat(answer.getMessage())
        .isNotBlank()
        .doesNotContain("SOME_FUTURE_REASON")
        .doesNotContain(RESOURCE)
        .doesNotContain("CONTACT")
        .doesNotContain("Contact");
  }

  /**
   * Master looked the label up in the enums and failed with {@link IllegalArgumentException} (400)
   * for an Event they did not hold; the label source still does. A controller refuses such a name
   * before it reaches a service anyway.
   */
  @Test
  @DisplayName("an Event no label exists for fails as master did, with IllegalArgumentException")
  void eventWithoutALabel_failsAsMasterDid() {
    when(negotiations.findNegotiationResourceStateById(NEGOTIATION, RESOURCE))
        .thenReturn(Optional.of("SUBMITTED"));

    assertThatThrownBy(
            () ->
                refusals.exceptionFor(
                    RESOURCE_LIFECYCLE,
                    "NOT_AN_EVENT",
                    refused(
                        FailureCategory.NO_TRANSITION,
                        "UNKNOWN_EVENT",
                        Map.of("event", "NOT_AN_EVENT", "definitionVersionId", 2L))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static FiringOutcome.Refused refused(
      FailureCategory category, String reasonCode, Map<String, Object> details) {
    return new FiringOutcome.Refused(category, reasonCode, details);
  }

  private static void assertConflict(
      RuntimeException answer, LifecycleProblemType type, String sentence) {
    assertThat(answer).isExactlyInstanceOf(LifecycleConflictException.class).hasMessage(sentence);
    assertThat(((LifecycleConflictException) answer).getType()).isEqualTo(type);
  }
}
