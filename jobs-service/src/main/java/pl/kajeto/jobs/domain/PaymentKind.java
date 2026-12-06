package pl.kajeto.jobs.domain;

/** Only a label for the tradesperson; both kinds count the same way towards "paid". */
public enum PaymentKind {
  /** Money taken before or at the start of the work. */
  ADVANCE,
  /** A regular payment. */
  PAYMENT
}
