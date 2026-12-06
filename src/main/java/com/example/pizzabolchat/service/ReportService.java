package com.example.pizzabolchat.service;

import com.example.pizzabolchat.model.Message;
import com.example.pizzabolchat.model.Reports;
import com.example.pizzabolchat.model.User;
import com.example.pizzabolchat.repository.ChatMemberRepository;
import com.example.pizzabolchat.repository.MessageRepository;
import com.example.pizzabolchat.repository.ReportRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ReportService {

    private final MessageRepository messageRepository;
    private final ChatMemberRepository chatMemberRepository;
    private final ReportRepository reportRepository;

    @Transactional
    public void reportMessage(User reporter, Long messageId, String reason) {
        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> new IllegalArgumentException("Сообщение не найдено"));
        User reportedUser = message.getSender();
        Long reporterId = reporter.getId();
        Long reportedUserId = reportedUser.getId();
        Long chatId = message.getChat().getId();

        if (reporterId.equals(reportedUserId)) {
            throw new IllegalStateException("Нельзя пожаловаться на своё сообщение");
        }
        if (!chatMemberRepository.existsByChatIdAndUserId(chatId, reporterId)) {
            throw new IllegalStateException("Пожаловаться может только участник переписки");
        }
        if (reportRepository.countPendingByChatAndReporterAndReportedUser(chatId, reporterId, reportedUserId) > 0) {
            throw new IllegalStateException("Вы уже пожаловались на этого пользователя в этой переписке");
        }

        Reports report = new Reports();
        report.setChat(message.getChat());
        report.setReporter(reporter);
        report.setReportedUser(reportedUser);
        report.setReason(reason == null || reason.isBlank() ? "user_report" : reason.trim());
        report.setStatus("pending");
        reportRepository.save(report);
    }
}
