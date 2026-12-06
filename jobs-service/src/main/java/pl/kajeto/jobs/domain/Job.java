package pl.kajeto.jobs.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.SQLRestriction;

/** A piece of work for one client of one tradesperson (the owner). Invisible once deleted. */
@Entity
@Table(name = "job")
@SQLRestriction("deleted_at IS NULL")
public class Job extends BaseEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "client_id", nullable = false)
  private Client client;

  @Column(nullable = false, length = 200)
  private String title;

  @Column(length = 300)
  private String address;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 30)
  private JobStatus status;

  @Column(name = "planned_start")
  private LocalDate plannedStart;

  @Column(name = "planned_end")
  private LocalDate plannedEnd;

  @Column(name = "agreed_price", nullable = false, precision = 12, scale = 2)
  private BigDecimal agreedPrice;

  @Column(nullable = false, precision = 12, scale = 2)
  private BigDecimal deposit;

  @Column(length = 2000)
  private String note;

  /**
   * Sum of the job's payments, computed by the database together with the job (one query, also for
   * a whole page). Read-only; {@code null} for a job that was just created in this transaction.
   */
  @Formula(
      "(select coalesce(sum(p.amount), 0) from payment p"
          + " where p.job_id = id and p.deleted_at is null)")
  private BigDecimal paymentsSum;

  protected Job() {}

  /** A new job always starts as {@link JobStatus#PLANNED}. */
  public Job(UUID id, TenantId owner, Client client, JobData data) {
    super(id, owner);
    this.status = JobStatus.PLANNED;
    apply(client, data);
  }

  /** Replaces the editable fields (not the status, see {@link #changeStatus}). */
  public void update(Client client, JobData data) {
    apply(client, data);
  }

  /**
   * @throws ConflictException when the transition is not allowed
   */
  public void changeStatus(JobStatus next) {
    Objects.requireNonNull(next, "next");
    if (!status.canMoveTo(next)) {
      throw new ConflictException(
          "A job cannot move from "
              + status
              + " to "
              + next
              + "; allowed: "
              + status.allowedNext());
    }
    this.status = next;
  }

  /** Deposit plus the recorded payments; the deposit counts as a payment. */
  public BigDecimal paidTotal() {
    return paidTotal(paymentsSum == null ? Money.zero() : new Money(paymentsSum));
  }

  /** Deposit counts as a payment; {@code paymentsSum} is the sum of the recorded payments. */
  public BigDecimal paidTotal(Money paymentsSum) {
    return deposit.add(paymentsSum.amount());
  }

  /** What is still owed; never negative (see {@link #overpaid}). */
  public BigDecimal toPay() {
    return toPay(paymentsSum == null ? Money.zero() : new Money(paymentsSum));
  }

  public BigDecimal toPay(Money paymentsSum) {
    return agreedPrice.subtract(paidTotal(paymentsSum)).max(BigDecimal.ZERO);
  }

  /** How much more than the price the client has paid; zero when not overpaid. */
  public BigDecimal overpaid() {
    return overpaid(paymentsSum == null ? Money.zero() : new Money(paymentsSum));
  }

  public BigDecimal overpaid(Money paymentsSum) {
    return paidTotal(paymentsSum).subtract(agreedPrice).max(BigDecimal.ZERO);
  }

  private void apply(Client client, JobData data) {
    this.client = Objects.requireNonNull(client, "client");
    this.title = data.title();
    // a copy, not a live link: later changes of the client's address do not rewrite old jobs
    this.address = data.address() != null ? data.address() : client.getAddress();
    this.plannedStart = data.plannedStart();
    this.plannedEnd = data.plannedEnd();
    this.agreedPrice = data.agreedPrice().amount();
    this.deposit = data.deposit().amount();
    this.note = data.note();
  }

  public Client getClient() {
    return client;
  }

  public String getTitle() {
    return title;
  }

  public String getAddress() {
    return address;
  }

  public JobStatus getStatus() {
    return status;
  }

  public LocalDate getPlannedStart() {
    return plannedStart;
  }

  public LocalDate getPlannedEnd() {
    return plannedEnd;
  }

  public BigDecimal getAgreedPrice() {
    return agreedPrice;
  }

  public BigDecimal getDeposit() {
    return deposit;
  }

  public String getNote() {
    return note;
  }
}
