package pl.kajeto.jobs.web;

import java.math.BigDecimal;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import pl.kajeto.jobs.domain.Job;
import pl.kajeto.jobs.domain.JobData;
import pl.kajeto.jobs.domain.Money;

/** DTO to domain and back. There is no way to set the owner or the status from a request. */
@Mapper(imports = Money.class)
public interface JobMapper {

  JobData toData(JobRequest request);

  JobData toData(JobUpdateRequest request);

  /** An absent price stays absent here; {@link JobData} turns it into 0.00. */
  default Money toMoney(BigDecimal amount) {
    return amount == null ? null : new Money(amount);
  }

  // payments arrive in the next PR; until then paidTotal is just the deposit
  @Mapping(target = "clientId", source = "client.id")
  @Mapping(target = "clientName", source = "client.name")
  @Mapping(target = "paidTotal", expression = "java(job.paidTotal(Money.zero()))")
  @Mapping(target = "toPay", expression = "java(job.toPay(Money.zero()))")
  JobResponse toResponse(Job job);
}
