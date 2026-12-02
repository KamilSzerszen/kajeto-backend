package pl.kajeto.jobs.web;

import org.mapstruct.Mapper;
import pl.kajeto.jobs.domain.Client;
import pl.kajeto.jobs.domain.ClientData;

/** DTO to domain and back. There is no way to set the owner from a request. */
@Mapper
public interface ClientMapper {

  ClientData toData(ClientRequest request);

  ClientData toData(ClientUpdateRequest request);

  ClientResponse toResponse(Client client);
}
