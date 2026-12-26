package com.example.BE.job.controller;

import com.example.BE.dto.ApplicationStatusHistoryDto;
import com.example.BE.dto.JobApplicationDto;
import com.example.BE.dto.JobDto;
import com.example.BE.dto.PageResponseDto;
import com.example.BE.dto.UpdateJobApplicationDto;
import com.example.BE.job.service.IJobService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/jobs")
@RequiredArgsConstructor
public class JobController {
    private final IJobService jobService;

    // Endpoint tìm kiếm và phân trang công khai (thay cho việc FE tải toàn bộ 1.000 job qua /companies/public).
    @GetMapping("/public")
    public ResponseEntity<PageResponseDto<JobDto>> searchPublicJobs(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String location,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String experienceLevel,
            @RequestParam(required = false) String workType,
            @RequestParam(required = false) BigDecimal salaryMin,
            @RequestParam(required = false) Boolean remote,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "recent") String sort) {
        PageResponseDto<JobDto> result = jobService.searchPublicJobs(
                q, location, category, experienceLevel, workType, salaryMin, remote, page, size, sort);
        return ResponseEntity.ok(result);
    }

    // Endpoint xem chi tiết 1 job công khai; trả HTTP 404 ProblemDetail nếu không tồn tại hoặc đang là DRAFT.
    @GetMapping("/{id}/public")
    public ResponseEntity<JobDto> getPublicJobById(@PathVariable Long id) {
        return ResponseEntity.ok(jobService.getPublicJobById(id));
    }

    @GetMapping("/employer")
    public ResponseEntity<List<JobDto>> getEmployerJobs(Authentication authentication) {
        String employerEmail = authentication.getName();
        List<JobDto> jobs = jobService.getEmployerJobs(employerEmail);
        return ResponseEntity.ok(jobs);
    }

    @PostMapping("/employer")
    public ResponseEntity<JobDto> createJob(@RequestBody @Valid JobDto jobDto, Authentication authentication) {
        String employerEmail = authentication.getName();
        JobDto createdJob = jobService.createJob(jobDto, employerEmail);
        return ResponseEntity.status(HttpStatus.CREATED).body(createdJob);

    }

    @PatchMapping("/{jobId}/status/employer")
    public ResponseEntity<?> updateJobStatus(
            @PathVariable Long jobId,
            @RequestBody Map<String, String> requestBody,
            Authentication authentication) {
        String employerEmail = authentication.getName();
        String status = requestBody.get("status");

        if (status == null || status.trim().isEmpty()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("message", "Status is required"));
        }
        JobDto updatedJob = jobService.updateJobStatus(jobId, status.toUpperCase(), employerEmail);
        return ResponseEntity.ok(updatedJob);
    }

    @GetMapping("/applications/{jobId}/employer")
    public ResponseEntity<List<JobApplicationDto>> getApplicationsByJobForEmployer(
            @PathVariable Long jobId,
            Authentication authentication) {
        List<JobApplicationDto> applications = jobService.getApplicationsByJobForEmployer(jobId,
                authentication.getName());
        return ResponseEntity.ok(applications);
    }

    @PatchMapping("/applications/employer")
    public ResponseEntity<String> updateJobApplication(
            @RequestBody @Valid UpdateJobApplicationDto updateJobApplicationDto,
            Authentication authentication) {
        boolean isUpdated = jobService.updateJobApplication(updateJobApplicationDto, authentication.getName());
        if (!isUpdated) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Failed to update application");
        }
        return ResponseEntity.ok("Application updated successfully");
    }

    // Endpoint xem timeline đơn ứng tuyển dành riêng cho Employer thuộc công ty đăng job.
    @GetMapping("/applications/{applicationId}/timeline/employer")
    public ResponseEntity<List<ApplicationStatusHistoryDto>> getApplicationTimelineForEmployer(
            @PathVariable Long applicationId,
            Authentication authentication) {
        List<ApplicationStatusHistoryDto> timeline = jobService.getApplicationTimelineForEmployer(applicationId,
                authentication.getName());
        return ResponseEntity.ok(timeline);
    }

}
