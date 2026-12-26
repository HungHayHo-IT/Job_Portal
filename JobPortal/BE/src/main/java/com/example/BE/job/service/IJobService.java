package com.example.BE.job.service;

import com.example.BE.dto.ApplicationStatusHistoryDto;
import com.example.BE.dto.JobApplicationDto;
import com.example.BE.dto.JobDto;
import com.example.BE.dto.PageResponseDto;
import com.example.BE.dto.UpdateJobApplicationDto;

import java.math.BigDecimal;
import java.util.List;

public interface IJobService {

    PageResponseDto<JobDto> searchPublicJobs(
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
    );

    JobDto getPublicJobById(Long id);

    List<JobDto> getEmployerJobs(String employerEmail);

    JobDto updateJobStatus(Long jobId, String status, String employerEmail);

    JobDto createJob(JobDto jobDto, String employerEmail);

    List<JobApplicationDto> getApplicationsByJobForEmployer(Long jobId, String employerEmail);

    boolean updateJobApplication(UpdateJobApplicationDto updateJobApplicationDto, String employerEmail);

    List<ApplicationStatusHistoryDto> getApplicationTimelineForEmployer(Long applicationId, String employerEmail);



}


