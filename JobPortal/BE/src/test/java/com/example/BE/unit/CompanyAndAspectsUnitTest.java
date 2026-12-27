package com.example.BE.unit;

import com.example.BE.aspects.LoginSuccessAuditAspect;
import com.example.BE.aspects.RegisterValidationAspect;
import com.example.BE.auth.AuthController;
import com.example.BE.company.controller.CompanyController;
import com.example.BE.company.mapper.CompanyMapper;
import com.example.BE.company.service.ICompanyService;
import com.example.BE.company.service.impl.ICompanyServiceImpl;
import com.example.BE.constants.ApplicationConstants;
import com.example.BE.contact.controller.ContactController;
import com.example.BE.contact.service.IContactService;
import com.example.BE.dto.CompanyDto;
import com.example.BE.dto.ContactRequestDto;
import com.example.BE.dto.LoginRequestDto;
import com.example.BE.dto.LoginResponseDto;
import com.example.BE.dto.RegisterRequestDto;
import com.example.BE.dto.UserDto;
import com.example.BE.entity.Company;
import com.example.BE.entity.JobPortalUser;
import com.example.BE.entity.Role;
import com.example.BE.exception.RegistrationValidationException;
import com.example.BE.repository.CompanyRepository;
import com.example.BE.repository.JobPortalUserRepository;
import com.example.BE.repository.RoleRepository;
import com.example.BE.security.util.JwtUtil;
import org.aspectj.lang.JoinPoint;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CompanyAndAspectsUnitTest {

    private CompanyDto sampleCompanyDto() {
        return new CompanyDto(1L, "Acme", "logo.png", "Tech", "Medium",
                BigDecimal.valueOf(4.2), "HCMC", 2020, "Desc", 50, "https://acme.example", null, List.of());
    }

    @Test
    void companyServiceAndControllerHandleCrudBranches() {
        CompanyMapper mapper = mock(CompanyMapper.class);
        CompanyRepository repo = mock(CompanyRepository.class);
        ICompanyServiceImpl service = new ICompanyServiceImpl(mapper, repo);
        Company company = new Company();
        company.setId(5L);
        CompanyDto dto = sampleCompanyDto();

        when(repo.findAllWithJobsByStatus(ApplicationConstants.ACTIVE_STATUS)).thenReturn(List.of(company));
        when(repo.findAll()).thenReturn(List.of(company));
        when(mapper.transformCompanyToDto(company)).thenReturn(dto);
        when(mapper.transformCompanyToDtoForAdmin(company)).thenReturn(dto);
        when(mapper.transformCompanyDtoToEntity(dto)).thenReturn(company);
        when(repo.save(company)).thenReturn(company);
        when(repo.updateCompanyDetails(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(1);

        assertEquals(1, service.getAllCompanies().size());
        assertEquals(1, service.getAllCompaniesForAdmin().size());
        assertTrue(service.createCompany(dto));
        assertTrue(service.updateCompanyDetails(5L, dto));
        service.deleteCompanyById(5L);
        verify(repo).deleteById(5L);

        ICompanyService mockService = mock(ICompanyService.class);
        CompanyController controller = new CompanyController(mockService);
        when(mockService.createCompany(dto)).thenReturn(false);
        when(mockService.updateCompanyDetails(1L, dto)).thenReturn(false);
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, controller.createCompany(dto).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, controller.updateCompanyDetails("1", dto).getStatusCode());
        when(mockService.createCompany(dto)).thenReturn(true);
        when(mockService.updateCompanyDetails(1L, dto)).thenReturn(true);
        assertEquals(HttpStatus.CREATED, controller.createCompany(dto).getStatusCode());
        assertEquals(HttpStatus.OK, controller.updateCompanyDetails("1", dto).getStatusCode());
    }

    @Test
    void contactControllerAndAuthControllerHandleErrorAndSuccessBranches() {
        IContactService contactService = mock(IContactService.class);
        ContactController contactController = new ContactController(contactService);
        ContactRequestDto req = new ContactRequestDto("A", "a@example.com", "Job Seeker", "Help", "Need support now");

        when(contactService.saveContact(req)).thenReturn(false);
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, contactController.saveContactMsg(req).getStatusCode());
        assertEquals(HttpStatus.OK, contactController.fetchOpenContacts("OPEN").getStatusCode());
        when(contactService.fetchNewContactMsgs()).thenReturn(List.of());
        assertEquals(HttpStatus.OK, contactController.fetchNewContactMsgs().getStatusCode());
        when(contactService.fetchNewContactMsgsWithSort("createdAt", "asc")).thenReturn(List.of());
        assertEquals(HttpStatus.OK, contactController.fetchNewContactMsgsWithSort("createdAt", "asc").getStatusCode());
        when(contactService.fetchNewContactMsgsWithPaginationAndSort(0, 10, "createdAt", "asc"))
                .thenReturn(Page.empty());
        assertEquals(HttpStatus.OK,
                contactController.fetchNewContactMsgsWithPaginationAndSort(0, 10, "createdAt", "asc").getStatusCode());
        when(contactService.closeContactMsg(1L, ApplicationConstants.CLOSED_MESSAGE)).thenReturn(false);
        assertEquals(HttpStatus.BAD_REQUEST, contactController.closeContactMsg("1").getStatusCode());

        RoleRepository roleRepo = mock(RoleRepository.class);
        JobPortalUserRepository userRepo = mock(JobPortalUserRepository.class);
        AuthenticationManager authManager = mock(AuthenticationManager.class);
        JwtUtil jwtUtil = mock(JwtUtil.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController authController = new AuthController(roleRepo, userRepo, authManager, jwtUtil, encoder);

        doThrow(new BadCredentialsException("bad")).when(authManager).authenticate(any());
        assertEquals(HttpStatus.UNAUTHORIZED,
                authController.apiLogin(new LoginRequestDto("u", "p")).getStatusCode());
        doThrow(new RuntimeException("boom")).when(authManager).authenticate(any());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR,
                authController.apiLogin(new LoginRequestDto("u", "p")).getStatusCode());

        Role seekerRole = new Role();
        seekerRole.setName(ApplicationConstants.ROLE_JOB_SEEKER);
        when(roleRepo.findRoleByName(ApplicationConstants.ROLE_JOB_SEEKER)).thenReturn(Optional.of(seekerRole));
        when(encoder.encode("password123")).thenReturn("hash");
        ResponseEntity<?> regRes = authController
                .registerUser(new RegisterRequestDto("Alice B", "a@example.com", "0901234567", "password123"));
        assertEquals(HttpStatus.CREATED, regRes.getStatusCode());
        assertFalse(regRes.getBody() == null);
    }

    @Test
    void registerValidationAndLoginAuditAspectsWorkCorrectly() {
        JobPortalUserRepository userRepo = mock(JobPortalUserRepository.class);
        RegisterValidationAspect aspect = new RegisterValidationAspect(userRepo);
        JoinPoint jp = mock(JoinPoint.class);
        RegisterRequestDto req = new RegisterRequestDto("Alice B", "dup@example.com", "0901234567", "password123");
        when(jp.getArgs()).thenReturn(new Object[]{req});

        when(userRepo.readUserByEmailOrMobileNumber("dup@example.com", "0901234567")).thenReturn(Optional.empty());
        aspect.validateBeforeRegister(jp);

        JobPortalUser existing = new JobPortalUser();
        existing.setEmail("dup@example.com");
        existing.setMobileNumber("0901234567");
        when(userRepo.readUserByEmailOrMobileNumber("dup@example.com", "0901234567"))
                .thenReturn(Optional.of(existing));
        assertThrows(RegistrationValidationException.class, () -> aspect.validateBeforeRegister(jp));

        LoginSuccessAuditAspect loginAspect = new LoginSuccessAuditAspect();
        UserDto dto = new UserDto();
        dto.setEmail("alice@example.com");
        dto.setRole(ApplicationConstants.ROLE_JOB_SEEKER);
        loginAspect.logSuccessfulLogin(jp, "ignored");
        loginAspect.logSuccessfulLogin(jp, ResponseEntity.ok("ignored"));
        loginAspect.logSuccessfulLogin(jp, ResponseEntity.ok(new LoginResponseDto("fail", null, null)));
        loginAspect.logSuccessfulLogin(jp, ResponseEntity.ok(new LoginResponseDto("OK", dto, "jwt")));
    }
}
