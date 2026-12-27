package com.example.BE.unit;

import com.example.BE.company.mapper.CompanyMapper;
import com.example.BE.constants.ApplicationConstants;
import com.example.BE.contact.mapper.ContactMapper;
import com.example.BE.dto.CompanyDto;
import com.example.BE.dto.ContactRequestDto;
import com.example.BE.dto.ContactResponseDto;
import com.example.BE.dto.JobApplicationDto;
import com.example.BE.dto.JobDto;
import com.example.BE.dto.ProfileDto;
import com.example.BE.dto.UserDto;
import com.example.BE.entity.Company;
import com.example.BE.entity.Contact;
import com.example.BE.entity.Job;
import com.example.BE.entity.JobApplication;
import com.example.BE.entity.JobPortalUser;
import com.example.BE.entity.Profile;
import com.example.BE.entity.Role;
import com.example.BE.job.mapper.JobMapper;
import com.example.BE.repository.JobPortalUserRepository;
import com.example.BE.security.TestJwtHelper;
import com.example.BE.security.util.ApplicationUtility;
import com.example.BE.security.util.JobPortalUsernamePwdAuthenticationProvider;
import com.example.BE.security.util.JwtUtil;
import com.example.BE.user.mapper.UserMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MapperAndAuthUnitTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private Company sampleCompany() {
        Company company = new Company();
        company.setId(10L);
        company.setName("Acme");
        company.setLogo("logo.png");
        company.setIndustry("Tech");
        company.setSize("Medium");
        company.setRating(BigDecimal.valueOf(4.5));
        company.setLocations("HCMC");
        company.setFounded(2020);
        company.setDescription("Desc");
        company.setEmployees(100);
        company.setWebsite("https://acme.example");
        company.setJobs(List.of());
        return company;
    }

    private Job sampleJob(Company company) {
        Job job = new Job();
        job.setId(20L);
        job.setTitle("Backend Engineer");
        job.setCompany(company);
        job.setLocation("Remote");
        job.setWorkType("Remote");
        job.setJobType("Full-time");
        job.setCategory("Technology");
        job.setExperienceLevel("Mid");
        job.setSalaryMin(BigDecimal.valueOf(1000));
        job.setSalaryMax(BigDecimal.valueOf(2000));
        job.setSalaryCurrency("USD");
        job.setSalaryPeriod("month");
        job.setDescription("Build APIs");
        job.setStatus("ACTIVE");
        job.setApplicationsCount(2);
        return job;
    }

    private JobPortalUser sampleUser(Company company) {
        Role role = new Role();
        role.setName(ApplicationConstants.ROLE_EMPLOYER);
        JobPortalUser user = new JobPortalUser();
        user.setId(30L);
        user.setName("Alice");
        user.setEmail("alice@example.com");
        user.setMobileNumber("0901234567");
        user.setPasswordHash("hashed");
        user.setRole(role);
        user.setCompany(company);
        return user;
    }

    private Profile sampleProfile(JobPortalUser user) {
        Profile profile = new Profile();
        profile.setId(40L);
        profile.setUser(user);
        profile.setJobTitle("Engineer");
        profile.setLocation("Hanoi");
        profile.setExperienceLevel("Mid");
        profile.setProfessionalBio("Bio");
        profile.setPortfolioWebsite("https://alice.example");
        profile.setProfilePicture(new byte[]{1, 2});
        profile.setProfilePictureName("pic.png");
        profile.setProfilePictureType("image/png");
        profile.setResume(new byte[]{3, 4});
        profile.setResumeName("cv.pdf");
        profile.setResumeType("application/pdf");
        profile.setCreatedAt(Instant.now());
        return profile;
    }

    @Test
    void userMapperMapsUserProfileJobAndApplication() throws IOException {
        UserMapper mapper = new UserMapper();
        Company company = sampleCompany();
        JobPortalUser user = sampleUser(company);
        Profile profile = sampleProfile(user);
        user.setProfile(profile);

        UserDto userDto = mapper.mapToUserDto(user);
        assertEquals(30L, userDto.getUserId());
        assertEquals("Acme", userDto.getCompanyName());

        ProfileDto withoutBin = mapper.mapToProfileDto(profile, false);
        assertNull(withoutBin.profilePicture());
        assertNull(withoutBin.resume());

        ProfileDto withBin = mapper.mapToProfileDto(profile, true);
        assertArrayEquals(new byte[]{1, 2}, withBin.profilePicture());
        assertArrayEquals(new byte[]{3, 4}, withBin.resume());

        Profile target = new Profile();
        MockMultipartFile pic = new MockMultipartFile("pic", "a.png", "image/png", new byte[]{5});
        MockMultipartFile resume = new MockMultipartFile("cv", "a.pdf", "application/pdf", new byte[]{6});
        mapper.mapToProfile(target, withBin, pic, resume);
        assertEquals("a.png", target.getProfilePictureName());
        assertEquals("a.pdf", target.getResumeName());

        MultipartFile brokenPic = mock(MultipartFile.class);
        when(brokenPic.isEmpty()).thenReturn(false);
        when(brokenPic.getBytes()).thenThrow(new IOException("disk"));
        assertThrows(RuntimeException.class, () -> mapper.mapToProfile(new Profile(), withBin, brokenPic, null));

        MultipartFile brokenResume = mock(MultipartFile.class);
        when(brokenResume.isEmpty()).thenReturn(false);
        when(brokenResume.getBytes()).thenThrow(new IOException("disk"));
        assertThrows(RuntimeException.class, () -> mapper.mapToProfile(new Profile(), withBin, null, brokenResume));

        JobApplication app = new JobApplication();
        app.setId(50L);
        app.setUser(user);
        app.setJob(sampleJob(company));
        app.setStatus("PENDING");
        JobApplicationDto appDto = mapper.mapToJobApplicationDto(app);
        assertEquals(50L, appDto.id());
        assertNotNull(appDto.userProfile());
    }

    @Test
    void jobCompanyAndContactMappersMapEntitiesAndDtos() {
        Company company = sampleCompany();
        Job job = sampleJob(company);
        company.setJobs(List.of(job));
        JobPortalUser user = sampleUser(company);
        user.setProfile(sampleProfile(user));
        JobApplication app = new JobApplication();
        app.setId(51L);
        app.setUser(user);
        app.setJob(job);
        app.setStatus("IN_REVIEW");

        JobMapper jobMapper = new JobMapper();
        JobDto jobDto = jobMapper.transformJobToDto(job);
        assertEquals("Backend Engineer", jobMapper.tranformDtoToEntity(jobDto).getTitle());
        assertEquals(51L, jobMapper.mapToJobApplicationDto(app).id());

        CompanyMapper companyMapper = new CompanyMapper();
        CompanyDto companyDto = companyMapper.transformCompanyToDto(company);
        assertEquals(1, companyDto.jobs().size());
        assertEquals(1, companyMapper.transformToDto(company).jobs().size());
        assertNull(companyMapper.transformCompanyToDtoForAdmin(company).jobs());
        assertEquals("Acme", companyMapper.transformCompanyDtoToEntity(companyDto).getName());

        ContactMapper contactMapper = new ContactMapper();
        Contact entity = contactMapper.transformToEntity(
                new ContactRequestDto("bob@example.com", "Message body here", "Bob", "Subject", "Job Seeker"));
        assertEquals("NEW", entity.getStatus());
        ContactResponseDto resp = contactMapper.transformToDto(entity);
        assertEquals("bob@example.com", resp.email());
    }

    @Test
    void jwtUtilAuthProviderAndApplicationUtilityWorkCorrectly() {
        MockEnvironment env = new MockEnvironment()
                .withProperty(ApplicationConstants.JWT_SECRET_KEY, TestJwtHelper.testSigningKey());
        JwtUtil jwtUtil = new JwtUtil(env);
        ReflectionTestUtils.setField(jwtUtil, "jwtIssuer", "Job Portal");
        ReflectionTestUtils.setField(jwtUtil, "jwtSubject", "JWT Token");
        ReflectionTestUtils.setField(jwtUtil, "jwtExpirationHours", 2);

        JobPortalUser user = sampleUser(sampleCompany());
        Authentication auth = new UsernamePasswordAuthenticationToken(
                user, null, List.of(new SimpleGrantedAuthority(ApplicationConstants.ROLE_EMPLOYER)));
        String token = jwtUtil.generateJwtToken(auth);
        assertNotNull(token);
        assertTrue(token.split("\\.").length == 3);

        JobPortalUserRepository userRepo = mock(JobPortalUserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        JobPortalUsernamePwdAuthenticationProvider provider = new JobPortalUsernamePwdAuthenticationProvider(userRepo,
                encoder);
        assertTrue(provider.supports(UsernamePasswordAuthenticationToken.class));

        when(userRepo.findJobPortalUserByEmail("missing@example.com")).thenReturn(Optional.empty());
        assertThrows(UsernameNotFoundException.class,
                () -> provider.authenticate(new UsernamePasswordAuthenticationToken("missing@example.com", "pw")));

        when(userRepo.findJobPortalUserByEmail("alice@example.com")).thenReturn(Optional.of(user));
        when(encoder.matches("bad", "hashed")).thenReturn(false);
        assertThrows(BadCredentialsException.class,
                () -> provider.authenticate(new UsernamePasswordAuthenticationToken("alice@example.com", "bad")));

        when(encoder.matches("ok", "hashed")).thenReturn(true);
        assertEquals(user, provider.authenticate(new UsernamePasswordAuthenticationToken("alice@example.com", "ok"))
                .getPrincipal());

        assertEquals(ApplicationConstants.SYSTEM, ApplicationUtility.getLoggedInUser());
        SecurityContextHolder.getContext().setAuthentication(auth);
        assertEquals("alice@example.com", ApplicationUtility.getLoggedInUser());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("plain-user", null, List.of()));
        assertEquals("plain-user", ApplicationUtility.getLoggedInUser());
    }
}
