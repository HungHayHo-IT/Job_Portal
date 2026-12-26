package com.example.BE.exception;

import com.example.BE.exception.ApiExceptions.BadRequestException;
import com.example.BE.exception.ApiExceptions.ConflictException;
import com.example.BE.exception.ApiExceptions.ForbiddenOperationException;
import com.example.BE.exception.ApiExceptions.ResourceNotFoundException;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Dùng @WebMvcTest để Jackson kích hoạt ProblemDetailJacksonMixin giống runtime thật.
@WebMvcTest(controllers = GlobalExceptionHandlerTest.TestExceptionController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class, GlobalExceptionHandlerTest.TestExceptionController.class})
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    record TestPayload(@NotBlank(message = "Name is required") String name) {
    }

    @RestController
    @RequestMapping("/test-errors")
    static class TestExceptionController {

        @GetMapping("/not-found")
        public void notFound() {
            throw new ResourceNotFoundException("Job not found: 42");
        }

        @GetMapping("/entity-not-found")
        public void entityNotFound() {
            throw new EntityNotFoundException("Entity missing");
        }

        @GetMapping("/forbidden")
        public void forbidden() {
            throw new ForbiddenOperationException("You do not have permission");
        }

        @GetMapping("/access-denied")
        public void accessDenied() {
            throw new AccessDeniedException("Forbidden resource");
        }

        @GetMapping("/conflict")
        public void conflict() {
            throw new ConflictException("You have already applied for this job");
        }

        @GetMapping("/register-conflict")
        public void registerConflict() {
            throw new RegistrationValidationException(Map.of("email", "Email is already registered"));
        }

        @GetMapping("/bad-request")
        public void badRequest() {
            throw new BadRequestException("Invalid status. Must be ACTIVE, CLOSED, or DRAFT");
        }

        @PostMapping("/validate")
        public void validate(@RequestBody @Valid TestPayload payload) {
        }

        @GetMapping("/unexpected")
        public void unexpected() {
            throw new RuntimeException("SQL syntax error near table users password_hash");
        }

        @GetMapping("/npe")
        public void npe() {
            throw new NullPointerException("sensitive internal null pointer");
        }
    }

    @Test
    void resourceNotFoundReturns404ProblemDetailWithMessage() throws Exception {
        mockMvc.perform(get("/test-errors/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:not-found"))
                .andExpect(jsonPath("$.title").value("Resource Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Job not found: 42"))
                .andExpect(jsonPath("$.instance").value("/test-errors/not-found"))
                .andExpect(jsonPath("$.message").value("Job not found: 42"));
    }

    @Test
    void entityNotFoundReturns404ProblemDetailWithMessage() throws Exception {
        mockMvc.perform(get("/test-errors/entity-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:not-found"))
                .andExpect(jsonPath("$.title").value("Resource Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Entity missing"))
                .andExpect(jsonPath("$.instance").value("/test-errors/entity-not-found"))
                .andExpect(jsonPath("$.message").value("Entity missing"));
    }

    @Test
    void forbiddenOperationReturns403ProblemDetailWithMessage() throws Exception {
        mockMvc.perform(get("/test-errors/forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:forbidden"))
                .andExpect(jsonPath("$.title").value("Access Denied"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("You do not have permission"))
                .andExpect(jsonPath("$.instance").value("/test-errors/forbidden"))
                .andExpect(jsonPath("$.message").value("You do not have permission"));
    }

    @Test
    void accessDeniedReturns403ProblemDetailWithMessage() throws Exception {
        mockMvc.perform(get("/test-errors/access-denied"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:forbidden"))
                .andExpect(jsonPath("$.title").value("Access Denied"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Forbidden resource"))
                .andExpect(jsonPath("$.instance").value("/test-errors/access-denied"))
                .andExpect(jsonPath("$.message").value("Forbidden resource"));
    }

    @Test
    void conflictReturns409ProblemDetailWithMessage() throws Exception {
        mockMvc.perform(get("/test-errors/conflict"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:conflict"))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("You have already applied for this job"))
                .andExpect(jsonPath("$.instance").value("/test-errors/conflict"))
                .andExpect(jsonPath("$.message").value("You have already applied for this job"));
    }

    @Test
    void registrationConflictReturns409WithFieldErrorsAndMessage() throws Exception {
        mockMvc.perform(get("/test-errors/register-conflict"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:conflict"))
                .andExpect(jsonPath("$.title").value("Registration Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Email is already registered"))
                .andExpect(jsonPath("$.instance").value("/test-errors/register-conflict"))
                .andExpect(jsonPath("$.message").value("Email is already registered"))
                .andExpect(jsonPath("$.errors.email").value("Email is already registered"));
    }

    @Test
    void badRequestReturns400ProblemDetailWithMessage() throws Exception {
        mockMvc.perform(get("/test-errors/bad-request"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:bad-request"))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid status. Must be ACTIVE, CLOSED, or DRAFT"))
                .andExpect(jsonPath("$.instance").value("/test-errors/bad-request"))
                .andExpect(jsonPath("$.message").value("Invalid status. Must be ACTIVE, CLOSED, or DRAFT"));
    }

    @Test
    void validationFailureReturns400WithErrorsAndMessage() throws Exception {
        mockMvc.perform(post("/test-errors/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:validation-failed"))
                .andExpect(jsonPath("$.title").value("Validation Failed"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Name is required"))
                .andExpect(jsonPath("$.instance").value("/test-errors/validate"))
                .andExpect(jsonPath("$.message").value("Name is required"))
                .andExpect(jsonPath("$.errors.name").value("Name is required"));
    }

    @Test
    void malformedJsonReturns400WithoutInternalDetails() throws Exception {
        MvcResult result = mockMvc.perform(post("/test-errors/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:bad-request"))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").exists())
                .andExpect(jsonPath("$.instance").value("/test-errors/validate"))
                .andExpect(jsonPath("$.message").exists())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains("com.example.BE"));
        assertFalse(body.contains("JsonParseException"));
    }

    @Test
    void unexpectedExceptionReturns500WithoutLeakingInternalDetails() throws Exception {
        MvcResult result = mockMvc.perform(get("/test-errors/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:internal-server-error"))
                .andExpect(jsonPath("$.title").value("Internal Server Error"))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred. Please try again later."))
                .andExpect(jsonPath("$.instance").value("/test-errors/unexpected"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred. Please try again later."))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains("SQL"));
        assertFalse(body.contains("password_hash"));
    }

    @Test
    void nullPointerExceptionReturns500WithoutLeakingInternalDetails() throws Exception {
        MvcResult result = mockMvc.perform(get("/test-errors/npe"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:jobportal:error:internal-server-error"))
                .andExpect(jsonPath("$.title").value("Internal Server Error"))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred. Please try again later."))
                .andExpect(jsonPath("$.instance").value("/test-errors/npe"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred. Please try again later."))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains("NullPointerException"));
        assertFalse(body.contains("sensitive internal"));
    }
}
