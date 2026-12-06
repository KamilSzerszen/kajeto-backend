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
import org.hibernate.annotations.SQLRestriction;

/**
 * Money received for one job. It carries its own owner (see V4), and the job never changes after
 * creation: a payment put on the wrong job is deleted and added again.
 */
@Entity
@Table(name = "payment")
@SQLRestriction("deleted_at IS NULL")
public class Payment extends BaseEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "job_id", nullable = false, updatable = false)
  private Job job;

  @Column(nullable = false, precision = 12, scale = 2)
  private BigDecimal amount;

  @Column(name = "paid_on", nullable = false)
  private LocalDate paidOn;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private PaymentKind kind;

  @Column(length = 500)
  private String note;

  protected Payment() {}

  public Payment(UUID id, TenantId owner, Job job, PaymentData data) {
    super(id, owner);
    this.job = Objects.requireNonNull(job, "job");
    apply(data);
  }

  /** Replaces the editable fields; the job stays. */
  public void update(PaymentData data) {
    apply(data);
  }

  private void apply(PaymentData data) {
    this.amount = data.amount().amount();
    this.paidOn = data.paidOn();
    this.kind = data.kind();
    this.note = data.note();
  }

  public Job getJob() {
    return job;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public LocalDate getPaidOn() {
    return paidOn;
  }

  public PaymentKind getKind() {
    return kind;
  }

  public String getNote() {
    return note;
  }
}
