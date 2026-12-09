package eu.bbmri_eric.negotiator.lifecycle.definition;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
interface StateRepository extends JpaRepository<State, Long> {

  /**
   * Every State of one Definition Version. Ordering by id keeps refusal messages that print the
   * State set stable across runs.
   */
  List<State> findByLifecycleDefinitionIdOrderById(long definitionVersionId);

  /** The State of this name in one Definition Version. Names are unique within a version. */
  Optional<State> findByLifecycleDefinitionIdAndName(long definitionVersionId, String name);

  /** Whether any Definition Version of this scope declares a State of this name. */
  boolean existsByNameAndLifecycleDefinitionScope(String name, DefinitionScope scope);
}
