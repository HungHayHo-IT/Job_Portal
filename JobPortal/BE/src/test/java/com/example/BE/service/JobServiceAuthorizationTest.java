package com.example.BE.service;

import com.example.BE.dto.JobApplicationDto;
import com.example.BE.dto.JobApplicationStatus;
import com.example.BE.dto.UpdateJobApplicationDto;
import com.example.BE.entity.Company;
import com.example.BE.entity.Job;
import com.example.BE.entity.JobApplication;
import com.example.BE.entity.JobPortalUser;
import com.example.BE.exception.ApiExceptions.BadRequestException;
import com.example.BE.exception.ApiExceptions.ForbiddenOperationException;
import com.example.BE.exception.ApiExceptions.ResourceNotFoundException;
import com.example.BE.job.mapper.JobMapper;
import com.example.BE.job.service.impl.JobServiceImpl;
import com.example.BE.outbox.OutboxService;
import com.example.BE.repository.ApplicationStatusHistoryRepository;
import com.example.BE.repository.JobApplicationRepository;
import com.example.BE.repository.JobPortalUserRepository;
import com.example.BE.repository.JobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// Unit test chống BOLA/IDOR cho luồng Employer xem và cập nhật đơn ứng tuyển.
@ExtendWith(MockitoExtension.class)
class JobServiceAuthorizationTest {

    @Mock
    private JobMapper jobMapper;

    @Mock
    private JobApplicationRepository jobApplicationRepository;

    @Mock
    private ApplicationStatusHistoryRepository applicationStatusHistoryRepository;

    @Mock
    private OutboxService outboxService;

    @Mock
    private JobRepository jobRepository;

    @Mock
    private JobPortalUserRepository userRepository;

    @InjectMocks
    private JobServiceImpl jobService;

    private JobPortalUser employerA;
    private JobPortalUser orphanEmployer;
    private Job jobA;
    private Job jobB;
    private JobApplication applicationA;
    private JobApplication applicationB;

    @BeforeEach
    void setUp() {
        Company companyA = new Company();
        companyA.setId(1L);

        Company companyB = new Company();
        companyB.setId(2L);

        employerA = new JobPortalUser();
        employerA.setEmail("employerA@techcorp.com");
        employerA.setCompany(companyA);

        orphanEmployer = new JobPortalUser();
        orphanEmployer.setEmail("orphan@example.com");
        orphanEmployer.setCompany(null);

        jobA = new Job();
        jobA.setId(10L);
        jobA.setCompany(companyA);

        jobB = new Job();
        jobB.setId(20L);
        jobB.setCompany(companyB);

        applicationA = new JobApplication();
        applicationA.setId(100L);
        applicationA.setJob(jobA);
        applicationA.setStatus("PENDING");

        applicationB = new JobApplication();
        applicationB.setId(200L);
        applicationB.setJob(jobB);
    }

    @Test
    void employerACannotReadApplicationsOfEmployerBJob() {
        when(userRepository.findJobPortalUserByEmail("employerA@techcorp.com"))
                .thenReturn(Optional.of(employerA));
        when(jobRepository.findById(20L)).thenReturn(Optional.of(jobB));

        assertThrows(ForbiddenOperationException.class,
                () -> jobService.getApplicationsByJobForEmployer(20L, "employerA@techcorp.com"));

        verifyNoInteractions(jobApplicationRepository);
    }

    @Test
    void employerWithoutCompanyCannotReadApplications() {
        when(userRepository.findJobPortalUserByEmail("orphan@example.com"))
                .thenReturn(Optional.of(orphanEmployer));

        assertThrows(ForbiddenOperationException.class,
                () -> jobService.getApplicationsByJobForEmployer(10L, "orphan@example.com"));

        verifyNoInteractions(jobRepository, jobApplicationRepository);
    }

    @Test
    void employerACanReadApplicationsOfOwnCompanyJob() {
        JobApplicationDto dto = mock(JobApplicationDto.class);
        when(userRepository.findJobPortalUserByEmail("employerA@techcorp.com"))
                .thenReturn(Optional.of(employerA));
        when(jobRepository.findById(10L)).thenReturn(Optional.of(jobA));
        when(jobApplicationRepository.findByJobIdOrderByAppliedAtAsc(10L))
                .thenReturn(List.of(applicationA));
        when(jobMapper.mapToJobApplicationDto(applicationA)).thenReturn(dto);

        List<JobApplicationDto> result = jobService.getApplicationsByJobForEmployer(10L, "employerA@techcorp.com");

        assertEquals(1, result.size());
        assertEquals(dto, result.get(0));
    }

    @Test
    void employerACannotUpdateApplicationOfEmployerBCompany() {
        UpdateJobApplicationDto dto = new UpdateJobApplicationDto(200L, JobApplicationStatus.REJECTED, "Not ours");
        when(userRepository.findJobPortalUserByEmail("employerA@techcorp.com"))
                .thenReturn(Optional.of(employerA));
        when(jobApplicationRepository.findByIdWithJobAndCompany(200L))
                .thenReturn(Optional.of(applicationB));

        assertThrows(ForbiddenOperationException.class,
                () -> jobService.updateJobApplication(dto, "employerA@techcorp.com"));

        verify(jobApplicationRepository, never()).updateStatusAndNotesById(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyString());
        verifyNoInteractions(outboxService);
    }

    @Test
    void employerWithoutCompanyCannotUpdateApplication() {
        UpdateJobApplicationDto dto = new UpdateJobApplicationDto(100L, JobApplicationStatus.IN_REVIEW, "Note");
        when(userRepository.findJobPortalUserByEmail("orphan@example.com"))
                .thenReturn(Optional.of(orphanEmployer));

        assertThrows(ForbiddenOperationException.class,
                () -> jobService.updateJobApplication(dto, "orphan@example.com"));

        verifyNoInteractions(jobApplicationRepository, outboxService);
    }

    @Test
    void employerACanUpdateApplicationOfOwnCompany() {
        UpdateJobApplicationDto dto = new UpdateJobApplicationDto(100L, JobApplicationStatus.IN_REVIEW, "Good fit");
        when(userRepository.findJobPortalUserByEmail("employerA@techcorp.com"))
                .thenReturn(Optional.of(employerA));
        when(jobApplicationRepository.findByIdWithJobAndCompany(100L))
                .thenReturn(Optional.of(applicationA));
        when(jobApplicationRepository.updateStatusAndNotesById("IN_REVIEW", "Good fit", 100L, "employerA@techcorp.com"))
                .thenReturn(1);

        boolean updated = jobService.updateJobApplication(dto, "employerA@techcorp.com");

        assertTrue(updated);
        verify(jobApplicationRepository).updateStatusAndNotesById("IN_REVIEW", "Good fit", 100L,
                "employerA@techcorp.com");
        verify(outboxService).recordStatusUpdated(applicationA, "PENDING", "IN_REVIEW", "Good fit",
                "employerA@techcorp.com");
    }

    @Test
    void readingApplicationsForMissingJobThrowsNotFound() {
        when(userRepository.findJobPortalUserByEmail("employerA@techcorp.com"))
                .thenReturn(Optional.of(employerA));
        when(jobRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> jobService.getApplicationsByJobForEmployer(999L, "employerA@techcorp.com"));
    }

    @Test
    void updatingMissingApplicationThrowsNotFound() {
        UpdateJobApplicationDto dto = new UpdateJobApplicationDto(999L, JobApplicationStatus.IN_REVIEW, "Note");
        when(userRepository.findJobPortalUserByEmail("employerA@techcorp.com"))
                .thenReturn(Optional.of(employerA));
        when(jobApplicationRepository.findByIdWithJobAndCompany(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> jobService.updateJobApplication(dto, "employerA@techcorp.com"));
        verifyNoInteractions(outboxService);
    }

    @Test
    void updateJobStatusWithInvalidStatusThrowsBadRequest() {
        assertThrows(BadRequestException.class,
                () -> jobService.updateJobStatus(10L, "INVALID", "employerA@techcorp.com"));
        verifyNoInteractions(userRepository, jobRepository);
    }

    @Test
    void updateJobStatusWithNullStatusThrowsBadRequest() {
        assertThrows(BadRequestException.class,
                () -> jobService.updateJobStatus(10L, null, "employerA@techcorp.com"));
        verifyNoInteractions(userRepository, jobRepository);
    }

    @Test
    void updateJobStatusForMissingJobThrowsNotFound() {
        when(userRepository.findJobPortalUserByEmail("employerA@techcorp.com"))
                .thenReturn(Optional.of(employerA));
        when(jobRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> jobService.updateJobStatus(999L, "CLOSED", "employerA@techcorp.com"));
    }

    @Test
    void updateJobStatusForOtherCompanyJobThrowsForbidden() {
        when(userRepository.findJobPortalUserByEmail("employerA@techcorp.com"))
                .thenReturn(Optional.of(employerA));
        when(jobRepository.findById(20L)).thenReturn(Optional.of(jobB));

        assertThrows(ForbiddenOperationException.class,
                () -> jobService.updateJobStatus(20L, "CLOSED", "employerA@techcorp.com"));
    }

    @Test
    void updateJobStatusWithoutCompanyThrowsForbidden() {
        when(userRepository.findJobPortalUserByEmail("orphan@example.com"))
                .thenReturn(Optional.of(orphanEmployer));

        assertThrows(ForbiddenOperationException.class,
                () -> jobService.updateJobStatus(10L, "CLOSED", "orphan@example.com"));
        verifyNoInteractions(jobRepository);
    }
}
