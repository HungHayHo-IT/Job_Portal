package com.example.BE.user.service.impl;

import com.example.BE.constants.ApplicationConstants;
import com.example.BE.dto.*;
import com.example.BE.entity.*;
import com.example.BE.exception.ApiExceptions.BadRequestException;
import com.example.BE.exception.ApiExceptions.ConflictException;
import com.example.BE.exception.ApiExceptions.ForbiddenOperationException;
import com.example.BE.exception.ApiExceptions.ResourceNotFoundException;
import com.example.BE.outbox.OutboxService;
import com.example.BE.repository.*;
import com.example.BE.user.mapper.UserMapper;
import com.example.BE.user.service.IUserService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserServiceImpl implements IUserService {

    private final UserMapper userMapper;
    private final JobPortalUserRepository jobPortalUserRepository;
    private final RoleRepository roleRepository;
    private final CompanyRepository companyRepository;
    private final ProfileRepository profileRepository;
    private final JobRepository jobRepository;
    private final JobApplicationRepository jobApplicationRepository;
    private final ApplicationStatusHistoryRepository applicationStatusHistoryRepository;
    private final OutboxService outboxService;
    private JobPortalUser requireUserByEmail(String userEmail) {
        return jobPortalUserRepository.findJobPortalUserByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with email: " + userEmail));
    }

    private Job requireJobById(Long jobId) {
        return jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found with ID: " + jobId));
    }

    @Override
    public Optional<UserDto> searchUserByEmail(String email) {
        return jobPortalUserRepository.findJobPortalUserByEmail(email).map(
                user -> userMapper.mapToUserDto(user)
        );
    }

    @Transactional
    @Override
    public UserDto elevateToEmployer(Long userId) {
        JobPortalUser jobPortalUser = jobPortalUserRepository.findById(userId).orElseThrow(
                () -> new ResourceNotFoundException("User not found with ID : " + userId)
        );

        if(ApplicationConstants.ROLE_EMPLOYER.equals(jobPortalUser.getRole().getName())){
            return userMapper.mapToUserDto(jobPortalUser);
        }

        if(ApplicationConstants.ROLE_ADMIN.equals(jobPortalUser.getRole().getName())){
            throw new BadRequestException("Cannot elevate admin user to employer role");
        }

        Role roleEmployer = roleRepository.findRoleByName(ApplicationConstants.ROLE_EMPLOYER).orElseThrow(
                () -> new ResourceNotFoundException("ROLE_EMPLOYER not found")
        );

        jobPortalUser.setRole(roleEmployer);

        return userMapper.mapToUserDto(jobPortalUser);
    }

    @Transactional
    @Override
    public UserDto assignCompanyToEmployer(Long userId, Long companyId) {
        JobPortalUser user = jobPortalUserRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + userId));


        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Company not found with ID: " + companyId));
        user.setCompany(company);
        return userMapper.mapToUserDto(user);
    }

    @Transactional
    @Override
    public ProfileDto createOrUpdateProfile(String userEmail, String profileJson,
                                            MultipartFile profilePicture, MultipartFile resume) throws JsonProcessingException {
        JobPortalUser user = requireUserByEmail(userEmail);
        Profile profile = user.getProfile();
        if (null == profile) {
            profile = new Profile();
            profile.setUser(user);
        }
        ObjectMapper objectMapper = new ObjectMapper();//ObjectMapper của Jackson dùng để chuyển chuỗi JSON thành object ProfileDto.
        // Parse JSON string to ProfileDto
        ProfileDto profileDto = objectMapper.readValue(profileJson, ProfileDto.class);
        Profile savedProfile = profileRepository.save(userMapper.mapToProfile(profile, profileDto, profilePicture, resume));
        return userMapper.mapToProfileDto(savedProfile, false);
    }

    @Override
    public ProfileDto getProfile(String userEmail) {
        JobPortalUser user = requireUserByEmail(userEmail);
        if (user.getProfile() == null) {
            return null;
        }
        return userMapper.mapToProfileDto(user.getProfile(), false);
    }

    @Override
    public ProfileDto getProfilePicture(String userEmail) {
        JobPortalUser user = requireUserByEmail(userEmail);
        if (user.getProfile() == null) {
            return null;
        }
        return userMapper.mapToProfileDto(user.getProfile(), true);
    }

    @Override
    public ProfileDto getResume(String userEmail) {
        JobPortalUser user = requireUserByEmail(userEmail);
        if (user.getProfile() == null) {
            return null;
        }
        return userMapper.mapToProfileDto(user.getProfile(), true);
    }

    @Transactional
    @Override
    public JobDto saveJob(String userEmail, Long jobId) {
        JobPortalUser user = requireUserByEmail(userEmail);
        Job job = requireJobById(jobId);
        user.getSavedJobs().add(job);
        return userMapper.transformJobToDto(job);
    }

    @Transactional
    @Override
    public void unsaveJob(String userEmail, Long jobId) {
        JobPortalUser user = requireUserByEmail(userEmail);
        Job job = requireJobById(jobId);
        user.getSavedJobs().remove(job);
    }

    @Override
    public List<JobDto> getSavedJobs(String userEmail) {
        JobPortalUser user = requireUserByEmail(userEmail);
        return user.getSavedJobs().stream().map(job -> userMapper.transformJobToDto(job))
                .collect(Collectors.toList());
    }

    @Transactional
    @Override
    public JobApplicationDto applyForJob(String userEmail, ApplyJobRequestDto applyJobRequestDto) {
        JobPortalUser user = requireUserByEmail(userEmail);
        Long jobId = applyJobRequestDto.jobId();
        Job job = requireJobById(jobId);
        // Chặn ứng tuyển vào job không mở hoặc đã hết hạn trước khi kiểm tra trùng đơn.
        if (!ApplicationConstants.ACTIVE_STATUS.equalsIgnoreCase(job.getStatus())) {
            throw new ConflictException("This job is not accepting applications");
        }
        if (job.getApplicationDeadline() != null && job.getApplicationDeadline().isBefore(Instant.now())) {
            throw new ConflictException("Application deadline for this job has passed");
        }
        if (jobApplicationRepository.existsByUserIdAndJobId(user.getId(), jobId)) {
            throw new ConflictException("You have already applied for this job");
        }
        // Chạy UPDATE atomic trước INSERT để lấy X-lock trên dòng jobs trước, tránh deadlock InnoDB
        // (do khóa ngoại FK từ job_applications sang jobs có thể gây nâng cấp lock S -> X khi chạy song song).
        // Nếu save bên dưới lỗi (ví dụ trùng đơn), @Transactional sẽ tự rollback lượt tăng này.
        jobRepository.incrementApplicationsCount(jobId);
        // Do clearAutomatically = true đã xóa entity khỏi persistence context, cần nạp lại Job và User
        // để UserMapper đọc job.getCompany() (LAZY) không bị LazyInitializationException và trả count mới nhất.
        Job refreshedJob = jobRepository.findById(jobId).orElse(job);
        JobPortalUser managedUser = jobPortalUserRepository.findById(user.getId()).orElse(user);
        JobApplication application = new JobApplication();
        application.setUser(managedUser);
        application.setJob(refreshedJob);
        application.setAppliedAt(Instant.now());
        application.setStatus(ApplicationConstants.PENDING);
        application.setCoverLetter(applyJobRequestDto.coverLetter());
        JobApplication saved = jobApplicationRepository.save(application);
        // Ghi mốc PENDING và sự kiện outbox trong cùng transaction để lỗi ghi outbox sẽ rollback luôn đơn ứng tuyển.
        outboxService.recordApplicationSubmitted(saved);
        return userMapper.mapToJobApplicationDto(saved);
    }

    @Transactional
    @Override
    public void withdrawApplication(String userEmail, Long jobId) {
        JobPortalUser user = requireUserByEmail(userEmail);
        if (!jobApplicationRepository.existsByUserIdAndJobId(user.getId(), jobId)) {
            throw new ResourceNotFoundException("You have not applied for this job");
        }
        // Giữ cùng thứ tự khóa như applyForJob (khóa dòng jobs trước khi xóa job_applications) để tránh deadlock.
        jobRepository.decrementApplicationsCount(jobId);
        int deleted = jobApplicationRepository.deleteByUserIdAndJobId(user.getId(), jobId);
        // Nếu deleted == 0 nghĩa là request song song khác đã xóa đơn trước -> ném lỗi để rollback lượt giảm ở trên.
        if (deleted == 0) {
            throw new ResourceNotFoundException("You have not applied for this job");
        }
    }

    @Override
    public List<JobApplicationDto> getJobSeekerApplications(String userEmail) {
        JobPortalUser user = requireUserByEmail(userEmail);
        return user.getJobApplications().stream().map(
                application -> userMapper.mapToJobApplicationDto(application)
                )
                .collect(Collectors.toList());
    }

    // Chặn BOLA/IDOR: chỉ chủ đơn ứng tuyển mới được xem lịch sử trạng thái.
    @Override
    public List<ApplicationStatusHistoryDto> getApplicationTimeline(Long applicationId, String userEmail) {
        JobPortalUser user = requireUserByEmail(userEmail);
        JobApplication application = jobApplicationRepository.findByIdWithUser(applicationId)
                .orElseThrow(() -> new ResourceNotFoundException("Job application not found: " + applicationId));
        if (application.getUser() == null || !user.getId().equals(application.getUser().getId())) {
            throw new ForbiddenOperationException("You do not have permission to view this application timeline");
        }
        return applicationStatusHistoryRepository.findByApplicationIdOrderByCreatedAtAscIdAsc(applicationId)
                .stream()
                .map(history -> ApplicationStatusHistoryDto.from(history, applicationId))
                .toList();
    }




}
