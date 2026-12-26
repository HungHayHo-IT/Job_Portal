package com.example.BE.job.service.impl;


import com.example.BE.dto.JobApplicationDto;
import com.example.BE.dto.JobDto;
import com.example.BE.dto.UpdateJobApplicationDto;
import com.example.BE.entity.Job;
import com.example.BE.entity.JobApplication;
import com.example.BE.entity.JobPortalUser;
import com.example.BE.job.mapper.JobMapper;
import com.example.BE.job.service.IJobService;
import com.example.BE.repository.JobApplicationRepository;
import com.example.BE.repository.JobPortalUserRepository;
import com.example.BE.repository.JobRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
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
        JobPortalUser employer = userRepository.findJobPortalUserByEmail(employerEmail)
                .orElseThrow(() -> new RuntimeException("Employer not found"));

        if (employer.getCompany() == null) {
            throw new RuntimeException("Employer does not have a company assigned");
        }

        List<Job> jobs = employer.getCompany().getJobs();
        return jobs.stream()
                .map(job -> jobMapper.transformJobToDto(job))
                .collect(Collectors.toList());
    }



    @Transactional
    @Override
    public JobDto updateJobStatus(Long jobId, String status, String employerEmail) {
        // Validate status
        if (!status.equals("ACTIVE") && !status.equals("CLOSED") && !status.equals("DRAFT")) {
            throw new RuntimeException("Invalid status. Must be ACTIVE, CLOSED, or DRAFT");
        }
        JobPortalUser employer = userRepository.findJobPortalUserByEmail(employerEmail)
                .orElseThrow(() -> new RuntimeException("Employer not found"));

        if (employer.getCompany() == null) {
            throw new RuntimeException("Employer does not have a company assigned");
        }
        Job job = employer.getCompany().getJobs().stream().filter(j -> j.getId().equals(jobId)).findFirst()
                .orElseThrow(() -> new RuntimeException("Job not found"));
        job.setStatus(status);
        return jobMapper.transformJobToDto(job);
    }



    @Override
    @Transactional
    public JobDto createJob(JobDto jobDto, String employerEmail) {
        // Validate employer and get their company
        JobPortalUser employer = userRepository.findJobPortalUserByEmail(employerEmail)
                .orElseThrow(() -> new RuntimeException("Employer not found"));
        if (employer.getCompany() == null) {
            throw new RuntimeException("Employer does not have a company assigned. Please contact admin.");
        }
        Job job = jobMapper.tranformDtoToEntity(jobDto);
        job.setPostedDate(Instant.now());
        job.setApplicationsCount(0);
        job.setStatus("DRAFT");
        job.setCompany(employer.getCompany());
        Job savedJob = jobRepository.save(job);
        return jobMapper.transformJobToDto(savedJob);
    }


    // Lấy companyId của Employer đang đăng nhập; không tìm thấy tài khoản hoặc chưa gắn công ty thì từ chối quyền.
    private Long requireEmployerCompanyId(String employerEmail) {
        JobPortalUser employer = userRepository.findJobPortalUserByEmail(employerEmail)
                .orElseThrow(() -> new AccessDeniedException("Employer not found"));
        if (employer.getCompany() == null || employer.getCompany().getId() == null) {
            throw new AccessDeniedException("Employer does not have a company assigned");
        }
        return employer.getCompany().getId();
    }

    @Override
    public List<JobApplicationDto> getApplicationsByJobForEmployer(Long jobId, String employerEmail) {
        Long employerCompanyId = requireEmployerCompanyId(employerEmail);
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new EntityNotFoundException("Job not found: " + jobId));
        // Chặn BOLA/IDOR: chỉ cho phép xem ứng viên của job thuộc công ty mình.
        if (job.getCompany() == null || !employerCompanyId.equals(job.getCompany().getId())) {
            throw new AccessDeniedException("You do not have permission to view applications for this job");
        }
        List<JobApplication> applications = jobApplicationRepository.findByJobIdOrderByAppliedAtAsc(jobId);
        return applications.stream()
                .map(jobApplication -> jobMapper.mapToJobApplicationDto(jobApplication))
                .collect(Collectors.toList());
    }


    @Transactional
    @Override
    public boolean updateJobApplication(UpdateJobApplicationDto dto, String employerEmail) {
        Long employerCompanyId = requireEmployerCompanyId(employerEmail);
        // Tải kèm job và company trước khi update để tránh implicit join trong JPQL UPDATE.
        JobApplication application = jobApplicationRepository.findByIdWithJobAndCompany(dto.applicationId())
                .orElseThrow(() -> new EntityNotFoundException("Job application not found: " + dto.applicationId()));
        // Chặn BOLA/IDOR: không cho phép sửa trạng thái/ghi chú đơn thuộc công ty khác.
        if (application.getJob() == null
                || application.getJob().getCompany() == null
                || !employerCompanyId.equals(application.getJob().getCompany().getId())) {
            throw new AccessDeniedException("You do not have permission to update this job application");
        }
        int updatedRows = jobApplicationRepository.updateStatusAndNotesById(
                dto.status().name(), dto.notes(), dto.applicationId(), employerEmail);
        return updatedRows > 0;
    }






}
