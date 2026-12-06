package com.example.pizzabolchat.dto;

import java.time.OffsetDateTime;
import java.util.List;

public final class SlopDtos {

    private SlopDtos() {
    }

    public record AskRequest(String question, String imageUrl) {
    }

    public record AnswerRequest(String text, String imageUrl) {
    }

    public record RateRequest(boolean like) {
    }

    public record ReportRequest(String reason) {
    }

    public record SlopDto(Long id, String question, OffsetDateTime deadlineAt, String questionImageUrl) {
    }

    public record MySlopDto(Long id, String question, String answer, String status,
                            OffsetDateTime answeredAt, boolean claimed,
                            String questionImageUrl, String answerImageUrl,
                            Long questionMessageId, Long answerMessageId,
                            Long questionAuthorId, Long answerAuthorId,
                            long answerLikes, long answerDislikes,
                            boolean answerRatedByCurrentUser) {
    }

    public record AnswerEvent(Long turnId, Long messageId, String question, String answer,
                              OffsetDateTime answeredAt, String imageUrl, Long responderId) {
    }

    public record HistoryMessage(String role, String content, OffsetDateTime createdAt,
                                 String imageUrl) {
    }

    public record ChatHistory(Long turnId, Long chatId, String status, OffsetDateTime answeredAt,
                              Long askerId, Long responderId,
                              List<HistoryMessage> messages) {
    }
}
