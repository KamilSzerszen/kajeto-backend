package pl.kajeto.jobs.web;

import java.math.BigDecimal;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import pl.kajeto.jobs.domain.Money;
import pl.kajeto.jobs.domain.Payment;
import pl.kajeto.jobs.service.PaymentService;

/** DTO to domain and back. There is no way to set the owner or the job from the body. */
@Mapper
public interface PaymentMapper {

  PaymentService.PaymentInput toInput(PaymentRequest request);

  PaymentService.PaymentInput toInput(PaymentUpdateRequest request);

  default Money toMoney(BigDecimal amount) {
    return amount == null ? null : new Money(amount);
  }

  @Mapping(target = "jobId", source = "job.id")
  PaymentResponse toResponse(Payment payment);

  default PaymentSummaryResponse toResponse(PaymentService.Summary summary) {
    return new PaymentSummaryResponse(summary.toCollect().amount(), summary.clientsCount());
  }
}
