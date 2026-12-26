package com.example.BE.job.spec;

import com.example.BE.constants.ApplicationConstants;
import com.example.BE.entity.Job;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Xây dựng điều kiện lọc động cho API tìm kiếm job công khai bằng JPA Specification.
public final class JobSpecifications {

    private static final char LIKE_ESCAPE_CHAR = '\\';

    private JobSpecifications() {
    }

    public static Specification<Job> filterPublicJobs(
            String keyword,
            String location,
            String category,
            String experienceLevel,
            String workType,
            BigDecimal salaryMin,
            Boolean remote
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            // API công khai chỉ trả job đang ACTIVE (không lộ DRAFT hoặc CLOSED).
            predicates.add(cb.equal(root.get("status"), ApplicationConstants.ACTIVE_STATUS));

            if (keyword != null && !keyword.isBlank()) {
                String pattern = containsPattern(keyword);
                Predicate titleMatch = cb.like(cb.lower(root.get("title")), pattern, LIKE_ESCAPE_CHAR);
                Predicate companyMatch = cb.like(cb.lower(root.get("company").get("name")), pattern, LIKE_ESCAPE_CHAR);
                predicates.add(cb.or(titleMatch, companyMatch));
            }

            if (location != null && !location.isBlank()) {
                String pattern = containsPattern(location);
                predicates.add(cb.like(cb.lower(root.get("location")), pattern, LIKE_ESCAPE_CHAR));
            }

            // So sánh bằng trực tiếp (không bọc LOWER) để MySQL tận dụng composite index đã tạo ở V4.
            if (category != null && !category.isBlank()) {
                predicates.add(cb.equal(root.get("category"), category.trim()));
            }
            if (experienceLevel != null && !experienceLevel.isBlank()) {
                predicates.add(cb.equal(root.get("experienceLevel"), experienceLevel.trim()));
            }
            if (workType != null && !workType.isBlank()) {
                predicates.add(cb.equal(root.get("workType"), workType.trim()));
            }
            if (salaryMin != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("salaryMin"), salaryMin));
            }
            if (remote != null) {
                predicates.add(cb.equal(root.get("remote"), remote));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    // Escape ký tự đặc biệt của LIKE (%, _, \) để chuỗi người dùng nhập không biến thành wildcard ngoài ý muốn.
    private static String containsPattern(String raw) {
        String normalized = raw.trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + normalized + "%";
    }
}
