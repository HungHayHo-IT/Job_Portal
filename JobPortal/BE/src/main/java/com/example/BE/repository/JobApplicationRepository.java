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

    // Delete an application by user ID and job ID
    void deleteByUserIdAndJobId(Long userId, Long jobId);

    // Find all applications by user ID
    List<JobApplication> findByUserIdOrderByAppliedAtDesc(Long userId);

    // Find applications by job ID
    List<JobApplication> findByJobIdOrderByAppliedAtAsc(Long jobId);

    // Tải kèm job và company trong 1 truy vấn để kiểm tra quyền sở hữu (chống BOLA/IDOR).
    @Query("SELECT ja FROM JobApplication ja JOIN FETCH ja.job j JOIN FETCH j.company WHERE ja.id = :id")
    Optional<JobApplication> findByIdWithJobAndCompany(@Param("id") Long id);

    @Modifying
    int updateStatusAndNotesById(@Param("status") String status, @Param("notes") String notes,
                                 @Param("id") Long id, @Param("updatedBy") String updatedBy);


}
