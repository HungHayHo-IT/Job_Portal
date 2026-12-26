package com.example.BE.dto;

import org.springframework.data.domain.Page;

import java.io.Serializable;
import java.util.List;

// DTO chuẩn trả về kết quả phân trang cho API tìm kiếm công khai (implement Serializable để tương thích Caffeine cache).
public record PageResponseDto<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext
) implements Serializable {

    public static <T> PageResponseDto<T> from(Page<T> pageData) {
        return new PageResponseDto<>(
                pageData.getContent(),
                pageData.getNumber(),
                pageData.getSize(),
                pageData.getTotalElements(),
                pageData.getTotalPages(),
                pageData.hasNext()
        );
    }
}
