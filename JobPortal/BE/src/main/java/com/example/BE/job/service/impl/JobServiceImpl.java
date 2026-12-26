package com.example.BE.job.service.impl;


import com.example.BE.dto.ApplicationStatusHistoryDto;
import com.example.BE.dto.JobApplicationDto;
import com.example.BE.dto.JobDto;
import com.example.BE.dto.PageResponseDto;
import com.example.BE.dto.UpdateJobApplicationDto;
import com.example.BE.entity.Job;
import com.example.BE.entity.JobApplication;
import com.example.BE.entity.JobPortalUser;
import com.example.BE.exception.ApiExceptions.BadRequestException;
import com.example.BE.exception.ApiExceptions.ForbiddenOperationException;
import com.example.BE.exception.ApiExceptions.ResourceNotFoundException;
import com.example.BE.job.mapper.JobMapper;
import com.example.BE.job.service.IJobService;
import com.example.BE.job.spec.JobSpecifications;
import com.example.BE.outbox.OutboxService;
import com.example.BE.repository.ApplicationStatusHistoryRepository;
import com.example.BE.repository.JobApplicationRepository;
import com.example.BE.repository.JobPortalUserRepository;
import com.example.BE.repository.JobRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobServiceImpl implements IJobService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;

    private final JobMapper jobMapper;
    private final JobApplicationRepository jobApplicationRepository;
    private final ApplicationStatusHistoryRepository applicationStatusHistoryRepository;
    private final OutboxService outboxService;
    private final JobRepository jobRepository;
    private final JobPortalUserRepository userRepository;

    // Cache kết quả tìm kiếm vào vùng "jobs" (đã được xóa tự động khi tạo hoặc đổi trạng thái job ở Task 6).
    @Override
    @Cacheable(cacheNames = "jobs")
    public PageResponseDto<JobDto> searchPublicJobs(
            String q,
            String location,
            String category,
            String experienceLevel,
            String workType,
            BigDecimal salaryMin,
            Boolean remote,
            int page,
            int size,
            String sort
    ) {
        // Chặn page âm và giới hạn size tối đa 50 để tránh client kéo toàn bộ bảng jobs trong 1 request.
        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        Sort resolvedSort = resolveSort(sort);
        Specification<Job> spec = JobSpecifications.filterPublicJobs(
                q, location, category, experienceLevel, workType, salaryMin, remote);
        Page<JobDto> resultPage = jobRepository
                .findAll(spec, PageRequest.of(safePage, safeSize, resolvedSort))
                .map(jobMapper::transformJobToDto);
        return PageResponseDto.from(resultPage);
    }

    @Override
    public JobDto getPublicJobById(Long id) {
        // Không lộ job DRAFT của nhà tuyển dụng ra endpoint công khai.
        Job job = jobRepository.findWithCompanyById(id)
                .filter(candidate -> !"DRAFT".equalsIgnoreCase(candidate.getStatus()))
                .orElseThrow(() -> new ResourceNotFoundException("Job not found: " + id));
        return jobMapper.transformJobToDto(job);
    }

    // Chỉ cho phép các khóa sắp xếp nằm trong whitelist và thêm id làm tiêu chí phụ để thứ tự phân trang ổn định.
    private Sort resolveSort(String sort) {
        if (sort == null) {
            return Sort.by(Sort.Order.desc("postedDate"), Sort.Order.desc("id"));
        }
        return switch (sort.trim().toLowerCase()) {
            case "salary-high" -> Sort.by(Sort.Order.desc("salaryMax"), Sort.Order.desc("id"));
            case "salary-low" -> Sort.by(Sort.Order.asc("salaryMin"), Sort.Order.asc("id"));
            case "company" -> Sort.by(
                    Sort.Order.asc("company.name"),
                    Sort.Order.desc("postedDate"),
                    Sort.Order.desc("id")
            );
            default -> Sort.by(Sort.Order.desc("postedDate"), Sort.Order.desc("id"));
        };
    }


    @Override
    public List<JobDto> getEmployerJobs(String employerEmail) {
        JobPortalUser employer = requireEmployerWithCompany(employerEmail);

        List<Job> jobs = employer.getCompany().getJobs();
        return jobs.stream()
                .map(job -> jobMapper.transformJobToDto(job))
                .collect(Collectors.toList());
    }



    // Xóa cache public-companies và jobs sau khi đổi trạng thái thành công để trang công khai không trả dữ liệu cũ.
    // Mặc định beforeInvocation = false nên nếu hàm ném lỗi (400/403/404) thì cache vẫn giữ nguyên.
    @Transactional
    @Override
    @CacheEvict(cacheNames = {"public-companies", "jobs"}, allEntries = true)
    public JobDto updateJobStatus(Long jobId, String status, String employerEmail) {
        if (status == null || (!"ACTIVE".equals(status) && !"CLOSED".equals(status) && !"DRAFT".equals(status))) {
            throw new BadRequestException("Invalid status. Must be ACTIVE, CLOSED, or DRAFT");
        }
        JobPortalUser employer = requireEmployerWithCompany(employerEmail);
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found: " + jobId));
        if (job.getCompany() == null || !employer.getCompany().getId().equals(job.getCompany().getId())) {
            throw new ForbiddenOperationException("You do not have permission to update this job");
        }
        job.setStatus(status);
        return jobMapper.transformJobToDto(job);
    }



    // Xóa cache public-companies và jobs ngay khi tạo job mới thành công (không xóa nếu bị lỗi phân quyền/validate).
    @Override
    @Transactional
    @CacheEvict(cacheNames = {"public-companies", "jobs"}, allEntries = true)
    public JobDto createJob(JobDto jobDto, String employerEmail) {
        JobPortalUser employer = requireEmployerWithCompany(employerEmail);
        Job job = jobMapper.tranformDtoToEntity(jobDto);
        job.setPostedDate(Instant.now());
        job.setApplicationsCount(0);
        job.setStatus("DRAFT");
        job.setCompany(employer.getCompany());
        Job savedJob = jobRepository.save(job);
        return jobMapper.transformJobToDto(savedJob);
    }


    // Lấy Employer đã gắn công ty; thiếu tài khoản trả 404, chưa gắn công ty trả 403.
    private JobPortalUser requireEmployerWithCompany(String employerEmail) {
        JobPortalUser employer = userRepository.findJobPortalUserByEmail(employerEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Employer not found"));
        if (employer.getCompany() == null || employer.getCompany().getId() == null) {
            throw new ForbiddenOperationException("Employer does not have a company assigned");
        }
        return employer;
    }

    @Override
    public List<JobApplicationDto> getApplicationsByJobForEmployer(Long jobId, String employerEmail) {
        Long employerCompanyId = requireEmployerWithCompany(employerEmail).getCompany().getId();
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found: " + jobId));
        // Chặn BOLA/IDOR: chỉ cho phép xem ứng viên của job thuộc công ty mình.
        if (job.getCompany() == null || !employerCompanyId.equals(job.getCompany().getId())) {
            throw new ForbiddenOperationException("You do not have permission to view applications for this job");
        }
        List<JobApplication> applications = jobApplicationRepository.findByJobIdOrderByAppliedAtAsc(jobId);
        return applications.stream()
                .map(jobApplication -> jobMapper.mapToJobApplicationDto(jobApplication))
                .collect(Collectors.toList());
    }


    @Transactional
    @Override
    public boolean updateJobApplication(UpdateJobApplicationDto dto, String employerEmail) {
        Long employerCompanyId = requireEmployerWithCompany(employerEmail).getCompany().getId();
        // Tải kèm job và company trước khi update để tránh implicit join trong JPQL UPDATE.
        JobApplication application = jobApplicationRepository.findByIdWithJobAndCompany(dto.applicationId())
                .orElseThrow(() -> new ResourceNotFoundException("Job application not found: " + dto.applicationId()));
        // Chặn BOLA/IDOR: không cho phép sửa trạng thái/ghi chú đơn thuộc công ty khác.
        if (application.getJob() == null
                || application.getJob().getCompany() == null
                || !employerCompanyId.equals(application.getJob().getCompany().getId())) {
            throw new ForbiddenOperationException("You do not have permission to update this job application");
        }
        String previousStatus = application.getStatus();
        int updatedRows = jobApplicationRepository.updateStatusAndNotesById(
                dto.status().name(), dto.notes(), dto.applicationId(), employerEmail);
        if (updatedRows > 0) {
            // Ghi lịch sử trạng thái và sự kiện outbox trong cùng transaction với thao tác cập nhật đơn.
            outboxService.recordStatusUpdated(
                    application,
                    previousStatus,
                    dto.status().name(),
                    dto.notes(),
                    employerEmail
            );
            return true;
        }
        return false;
    }

    // Chặn BOLA/IDOR: chỉ Employer thuộc đúng công ty đăng job mới được xem timeline ứng viên.
    @Override
    public List<ApplicationStatusHistoryDto> getApplicationTimelineForEmployer(Long applicationId, String employerEmail) {
        Long employerCompanyId = requireEmployerWithCompany(employerEmail).getCompany().getId();
        JobApplication application = jobApplicationRepository.findByIdWithJobAndCompany(applicationId)
                .orElseThrow(() -> new ResourceNotFoundException("Job application not found: " + applicationId));
        if (application.getJob() == null
                || application.getJob().getCompany() == null
                || !employerCompanyId.equals(application.getJob().getCompany().getId())) {
            throw new ForbiddenOperationException("You do not have permission to view this application timeline");
        }
        return applicationStatusHistoryRepository.findByApplicationIdOrderByCreatedAtAscIdAsc(applicationId)
                .stream()
                .map(history -> ApplicationStatusHistoryDto.from(history, applicationId))
                .toList();
    }






}
