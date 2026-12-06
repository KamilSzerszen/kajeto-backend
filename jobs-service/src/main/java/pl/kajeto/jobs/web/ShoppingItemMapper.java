package pl.kajeto.jobs.web;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import pl.kajeto.jobs.domain.ShoppingItem;
import pl.kajeto.jobs.domain.ShoppingItemData;

/** DTO to domain and back. There is no way to set the owner or "bought" at creation. */
@Mapper
public interface ShoppingItemMapper {

  ShoppingItemData toData(ShoppingItemRequest request);

  ShoppingItemData toData(ShoppingItemUpdateRequest request);

  @Mapping(target = "jobId", source = "job.id")
  ShoppingItemResponse toResponse(ShoppingItem item);
}
