package eu.bbmri_eric.negotiator.negotiation.dto;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Collection;
import java.util.Objects;

/**
 * Checks {@link KnownNegotiationStateNames} against the Negotiation-scope Definition Versions
 * rather than a hand-kept list, so the check cannot drift from the States that exist. A name any
 * version declares is known, because the filter spans Negotiations pinned to every version.
 */
class KnownNegotiationStateNamesValidator
    implements ConstraintValidator<KnownNegotiationStateNames, Collection<String>> {

  private final LifecycleDescriptions descriptions;

  KnownNegotiationStateNamesValidator(LifecycleDescriptions descriptions) {
    this.descriptions = descriptions;
  }

  @Override
  public boolean isValid(Collection<String> names, ConstraintValidatorContext context) {
    if (Objects.isNull(names)) {
      return true;
    }
    return names.stream().allMatch(this::isKnown);
  }

  private boolean isKnown(String name) {
    return Objects.isNull(name) || descriptions.isNegotiationStateName(name);
  }
}
