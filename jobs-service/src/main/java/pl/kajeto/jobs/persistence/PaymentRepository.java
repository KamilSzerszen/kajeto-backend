package pl.kajeto.jobs.persistence;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pl.kajeto.jobs.domain.Payment;

/** Every method carries the owner; there is no way to read a payment without one. */
public interface PaymentRepository extends JpaRepository<Payment, UUID> {

  Optional<Payment> findByIdAndOwnerIdAndDeletedAtIsNull(UUID id, UUID ownerId);

  /** Oldest payment first, so the list reads like a ledger. */
  List<Payment> findByJobIdAndOwnerIdAndDeletedAtIsNullOrderByPaidOnAscCreatedAtAsc(
      UUID jobId, UUID ownerId);

  /** "To collect": what is still owed on jobs that are not cancelled, and from how many clients. */
  @Query(
      value =
          """
          SELECT COALESCE(SUM(due), 0) AS to_collect, COUNT(DISTINCT client_id) AS clients_count
          FROM (
            SELECT j.client_id,
                   j.agreed_price - j.deposit - COALESCE(
                     (SELECT SUM(p.amount) FROM payment p
                       WHERE p.job_id = j.id AND p.owner_id = j.owner_id
                         AND p.deleted_at IS NULL), 0) AS due
            FROM job j
            WHERE j.owner_id = :ownerId AND j.deleted_at IS NULL AND j.status <> 'CANCELLED'
          ) t
          WHERE due > 0
          """,
      nativeQuery = true)
  ToCollectRow toCollect(@Param("ownerId") UUID ownerId);

  /** One row of the summary query. */
  interface ToCollectRow {
    BigDecimal getToCollect();

    long getClientsCount();
  }
}
