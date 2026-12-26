package com.example.BE.repository;

import com.example.BE.entity.JobApplication;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface JobApplicationRepository extends JpaRepository<JobApplication, Long> {

    boolean existsByUserIdAndJobId(Long userId, Long jobId);

    // Dùng JPQL @Modifying trả về số dòng đã xóa (int): nếu 2 request rút đơn chạy song song,
    // request đến sau sẽ nhận 0 để service biết và rollback lượt giảm applications_count.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM JobApplication ja WHERE ja.user.id = :userId AND ja.job.id = :jobId")
    int deleteByUserIdAndJobId(@Param("userId") Long userId, @Param("jobId") Long jobId);

    // Find all applications by user ID
    List<JobApplication> findByUserIdOrderByAppliedAtDesc(Long userId);

    // Find applications by job ID
    List<JobApplication> findByJobIdOrderByAppliedAtAsc(Long jobId);

    // Tải kèm job, company và user trong 1 truy vấn để kiểm tra quyền sở hữu và tạo payload outbox không phát sinh thêm SELECT lazy.
    @Query("SELECT ja FROM JobApplication ja JOIN FETCH ja.job j JOIN FETCH j.company JOIN FETCH ja.user WHERE ja.id = :id")
    Optional<JobApplication> findByIdWithJobAndCompany(@Param("id") Long id);

    // Tải kèm user trong 1 truy vấn để kiểm tra quyền sở hữu đơn khi Job Seeker xem timeline.
    @Query("SELECT ja FROM JobApplication ja JOIN FETCH ja.user WHERE ja.id = :id")
    Optional<JobApplication> findByIdWithUser(@Param("id") Long id);

    @Modifying
    int updateStatusAndNotesById(@Param("status") String status, @Param("notes") String notes,
                                 @Param("id") Long id, @Param("updatedBy") String updatedBy);


}
