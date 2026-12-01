package kz.rm.crm;

import org.springframework.data.domain.Page;
import java.util.List;

/** Stable list representation independent of Spring Data's serialization. */
public record CrmHttpPage<T>(List<T> items,int page,int size,long totalElements,int totalPages) {
    static <T> CrmHttpPage<T> from(Page<T> source) {
        return new CrmHttpPage<>(source.getContent(),source.getNumber(),source.getSize(),source.getTotalElements(),source.getTotalPages());
    }
}
