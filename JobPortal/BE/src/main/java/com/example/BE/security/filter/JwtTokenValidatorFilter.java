package com.example.BE.security.filter;

import com.example.BE.constants.ApplicationConstants;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RequiredArgsConstructor
public class JwtTokenValidatorFilter extends OncePerRequestFilter {

    private final AntPathMatcher pathMatcher = new AntPathMatcher();
    private final List<String> publicPaths;
    // Truyền Environment qua constructor vì filter được tạo bằng `new` nên tự nó không đọc được cấu hình Spring/@TestPropertySource.
    private final Environment environment;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String authHeader = request.getHeader(ApplicationConstants.JWT_HEADER);
        if (authHeader != null) {
            // Chặn sớm header không có prefix "Bearer " để tránh StringIndexOutOfBoundsException khi gọi substring(7).
            if (!authHeader.startsWith("Bearer ")) {
                SecurityContextHolder.clearContext();
                writeUnauthorized(response, "Invalid Authorization header");
                return;
            }

            String jwt = authHeader.substring(7).trim();
            if (jwt.isEmpty()) {
                SecurityContextHolder.clearContext();
                writeUnauthorized(response, "Invalid Authorization header");
                return;
            }

            try {
                // Ưu tiên JWT_SECRET từ Spring Environment, fallback sang biến môi trường hệ thống; thiếu secret thì chặn luôn (fail closed).
                String secret = environment != null
                        ? environment.getProperty(ApplicationConstants.JWT_SECRET_KEY)
                        : null;
                if (secret == null || secret.isBlank()) {
                    secret = ApplicationConstants.JWT_SECRET_DEFAULT_VALUE;
                }
                if (secret == null || secret.isBlank()) {
                    SecurityContextHolder.clearContext();
                    writeUnauthorized(response, "Authentication service misconfigured");
                    return;
                }

                SecretKey secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
                Claims claims = Jwts.parser()
                        .verifyWith(secretKey)
                        .build()
                        .parseSignedClaims(jwt)
                        .getPayload();
                String username = claims.get("email", String.class);
                String roles = claims.get("roles", String.class);
                // Đảm bảo token có đủ thông tin email và roles trước khi gắn vào SecurityContext.
                if (username == null || username.isBlank() || roles == null || roles.isBlank()) {
                    SecurityContextHolder.clearContext();
                    writeUnauthorized(response, "Invalid token");
                    return;
                }

                Authentication authentication = new UsernamePasswordAuthenticationToken(
                        username,
                        null,
                        AuthorityUtils.commaSeparatedStringToAuthorityList(roles)
                );
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (ExpiredJwtException exception) {
                // Filter này chạy trước ExceptionTranslationFilter nên tự ghi 401 JSON thay vì ném lỗi (sẽ thành 500).
                SecurityContextHolder.clearContext();
                writeUnauthorized(response, "Token expired");
                return;
            } catch (JwtException | IllegalArgumentException exception) {
                SecurityContextHolder.clearContext();
                writeUnauthorized(response, "Invalid token");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    // Bỏ qua kiểm tra JWT trên route public để token cũ/hỏng ở client không làm chặn login hoặc API công khai.
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return publicPaths.stream().anyMatch(publicPath -> pathMatcher.match(publicPath, path));
    }

    private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\": \"Unauthorized\", \"message\": \"" + message + "\"}");
    }
}
