package com.example.pizzabolchat.dto;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

public final class AdminDtos {

    private AdminDtos() {
    }

    public record AdminLoginResponse(
            String token,
            String email,
            String role
    ) {
    }

    public record AdminUserDto(
            Long id,
            String email,
            boolean isBanned,
            String role,
            LocalDateTime createdAt,
            long pendingReports
    ) {
    }

    public record AdminHistoryMessageDto(
            String sender,
            String receiver,
            String text,
            OffsetDateTime createdAt,
            String imageUrl,
            String messageType
    ) {
    }
}
