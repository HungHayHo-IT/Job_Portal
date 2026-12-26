package com.example.BE.job.service.impl;


import com.example.BE.dto.JobApplicationDto;
import com.example.BE.dto.JobDto;
import com.example.BE.dto.UpdateJobApplicationDto;
import com.example.BE.entity.Job;
import com.example.BE.entity.JobApplication;
import com.example.BE.entity.JobPortalUser;
import com.example.BE.exception.ApiExceptions.BadRequestException;
import com.example.BE.exception.ApiExceptions.ForbiddenOperationException;
import com.example.BE.exception.ApiExceptions.ResourceNotFoundException;
import com.example.BE.job.mapper.JobMapper;
import com.example.BE.job.service.IJobService;
import com.example.BE.repository.JobApplicationRepository;
import com.example.BE.repository.JobPortalUserRepository;
import com.example.BE.repository.JobRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobServiceImpl implements IJobService {

    private final JobMapper jobMapper;
    private final JobApplicationRepository jobApplicationRepository;
    private final JobRepository jobRepository;
    private final JobPortalUserRepository userRepository;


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
        int updatedRows = jobApplicationRepository.updateStatusAndNotesById(
                dto.status().name(), dto.notes(), dto.applicationId(), employerEmail);
        return updatedRows > 0;
    }






}
