package kz.rm.http;

import org.springframework.data.domain.Page;
import java.util.List;

/** Stable REST page contract, independent of Spring Data's JSON representation. */
public record BusinessHttpPage<T>(List<T> items,int page,int size,long totalElements,int totalPages) {
    public BusinessHttpPage { items=List.copyOf(items); }
    public static <T> BusinessHttpPage<T> from(Page<T> source) {
        return new BusinessHttpPage<>(source.getContent(),source.getNumber(),source.getSize(),source.getTotalElements(),source.getTotalPages());
    }
}
