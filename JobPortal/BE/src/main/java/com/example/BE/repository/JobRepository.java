package com.example.BE.repository;

import com.example.BE.entity.Job;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface JobRepository extends JpaRepository<Job, Long>, JpaSpecificationExecutor<Job> {
    List<Job> findByStatusOrderByPostedDateDesc(String status);

    // Nạp kèm company trong 1 truy vấn để tránh N+1 khi map sang JobDto ở kết quả phân trang.
    @Override
    @EntityGraph(attributePaths = "company")
    Page<Job> findAll(Specification<Job> spec, Pageable pageable);

    // Tải chi tiết 1 job cùng thông tin company trong 1 truy vấn duy nhất.
    @EntityGraph(attributePaths = "company")
    Optional<Job> findWithCompanyById(Long id);

    // Cập nhật tăng trực tiếp dưới DB (atomic) để tránh mất lượt đếm khi nhiều người nộp đơn cùng lúc;
    // COALESCE giúp xử lý trường hợp cột applications_count đang NULL;
    // flushAutomatically/clearAutomatically đồng bộ cache tầng 1 của Hibernate sau câu UPDATE bulk.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Job j SET j.applicationsCount = COALESCE(j.applicationsCount, 0) + 1 WHERE j.id = :jobId")
    int incrementApplicationsCount(@Param("jobId") Long jobId);

    // Giảm trực tiếp dưới DB và chặn đáy ở 0 (không cho âm kể cả khi giá trị cũ là 0 hoặc NULL).
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Job j SET j.applicationsCount = CASE WHEN j.applicationsCount > 0 THEN j.applicationsCount - 1 ELSE 0 END WHERE j.id = :jobId")
    int decrementApplicationsCount(@Param("jobId") Long jobId);
}
