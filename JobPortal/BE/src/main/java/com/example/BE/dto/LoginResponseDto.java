package com.example.BE.dto;

// Giữ nguyên tên trường message, userDto, jwt để tương thích với FE AuthContext.jsx.
public record LoginResponseDto(String message, UserDto userDto, String jwt) {
}
