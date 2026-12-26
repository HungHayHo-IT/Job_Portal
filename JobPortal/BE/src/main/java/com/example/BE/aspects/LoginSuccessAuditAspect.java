package com.example.BE.aspects;

import com.example.BE.dto.LoginResponseDto;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Aspect
@Component
@Slf4j
public class LoginSuccessAuditAspect {

    @AfterReturning(
            pointcut = "execution(* com.example.BE.auth.AuthController.apiLogin(..))",
            returning = "response"
    )
    public void logSuccessfulLogin(JoinPoint joinPoint, Object response) {

        if (!(response instanceof ResponseEntity<?> responseEntity)) {
            return;
        }
        Object body = responseEntity.getBody();
        if (!(body instanceof LoginResponseDto loginResponse)) {
            return;
        }
        // Only log if login is really successful
        if (loginResponse.userDto() != null) {
            String username = loginResponse.userDto().getEmail(); // or username
            String role = loginResponse.userDto().getRole();
            log.info("LOGIN SUCCESS | User: {} | Role: {}", username, role);
        }
    }

}
