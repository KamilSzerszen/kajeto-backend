package pl.kajeto.jobs.architecture;

import static com.tngtech.archunit.core.domain.JavaAccess.Predicates.targetOwner;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.repository.Repository;

/** Rules that keep one tenant away from another tenant's rows. */
final class TenantIsolationRules {

  /** Repository methods that look rows up (or count/delete them) without an owner. */
  static final String UNSCOPED_METHODS =
      "findById|getById|getReferenceById|findAllById|existsById|deleteById|deleteAllById"
          + "|findAll|deleteAll|count";

  /**
   * An unscoped call: one of {@link #UNSCOPED_METHODS}, except {@code findAll(Specification, ...)}.
   * That overload is how lists are read, and the specification comes from a factory that cannot be
   * called without an owner (for example {@code ClientSpecifications.forOwner}).
   */
  static final DescribedPredicate<JavaCall<?>> UNSCOPED_CALL =
      DescribedPredicate.describe(
          "an unscoped repository method",
          call -> {
            String name = call.getTarget().getName();
            if (!name.matches(UNSCOPED_METHODS)) {
              return false;
            }
            List<JavaClass> parameters = call.getTarget().getRawParameterTypes();
            boolean specificationSearch =
                name.equals("findAll")
                    && !parameters.isEmpty()
                    && parameters.get(0).isAssignableTo(Specification.class);
            return !specificationSearch;
          });

  static final ArchRule NO_UNSCOPED_REPOSITORY_CALLS =
      noClasses()
          .should()
          .callMethodWhere(UNSCOPED_CALL.and(targetOwner(assignableTo(Repository.class))))
          .as("repositories must be queried with an owner (no findById/findAll/count/...)")
          .allowEmptyShould(true);

  private TenantIsolationRules() {}
}
