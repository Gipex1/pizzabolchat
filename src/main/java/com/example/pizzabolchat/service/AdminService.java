package com.example.pizzabolchat.service;

import com.example.pizzabolchat.dto.AdminDtos.AdminHistoryMessageDto;
import com.example.pizzabolchat.dto.AdminDtos.AdminLoginResponse;
import com.example.pizzabolchat.dto.AdminDtos.AdminUserDto;
import com.example.pizzabolchat.model.ChatMember;
import com.example.pizzabolchat.model.Message;
import com.example.pizzabolchat.model.User;
import com.example.pizzabolchat.model.UserRole;
import com.example.pizzabolchat.repository.AuthSessionRepository;
import com.example.pizzabolchat.repository.ChatMemberRepository;
import com.example.pizzabolchat.repository.MessageRepository;
import com.example.pizzabolchat.repository.ReportRepository;
import com.example.pizzabolchat.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AdminService {

    private final UserService userService;
    private final UserRepository userRepository;
    private final AuthSessionRepository authSessionRepository;
    private final ChatMemberRepository chatMemberRepository;
    private final MessageRepository messageRepository;
    private final ReportRepository reportRepository;

    @Transactional
    public AdminLoginResponse login(String email, String password) {
        String token = userService.loginAdmin(email, password);
        User user = userService.getUserByEmail(email);
        return new AdminLoginResponse(token, user.getEmail(), user.getRole().name());
    }

    @Transactional(readOnly = true)
    public List<AdminUserDto> getUsers(String token) {
        userService.requireStaff(token);

        Map<Long, Long> pendingReportsByUser = new HashMap<>();
        for (Object[] row : reportRepository.findPendingCountsByReportedUser()) {
            pendingReportsByUser.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }

        return userRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .map(user -> new AdminUserDto(
                        user.getId(),
                        user.getEmail(),
                        user.isBanned(),
                        user.getRole() == null ? UserRole.user.name() : user.getRole().name(),
                        user.getCreatedAt(),
                        pendingReportsByUser.getOrDefault(user.getId(), 0L)))
                .sorted(Comparator.comparingLong(AdminUserDto::pendingReports)
                        .reversed()
                        .thenComparing(AdminUserDto::id))
                .toList();
    }

    @Transactional
    public void ban(String token, Long userId) {
        changeBanState(token, userId, true);
    }

    @Transactional
    public void unban(String token, Long userId) {
        changeBanState(token, userId, false);
    }

    private void changeBanState(String token, Long userId, boolean banned) {
        User actor = userService.requireStaff(token);
        User target = userService.getUserById(userId);

        if (!banned) {
            target.setBanned(false);
            userRepository.save(target);
            return;
        }

        if (actor.getId().equals(target.getId())) {
            throw new IllegalArgumentException("Нельзя заблокировать самого себя");
        }

        if (target.getRole() == UserRole.admin) {
            if (actor.getRole() != UserRole.admin) {
                throw new IllegalStateException("Только администратор может блокировать администратора");
            }
            if (userRepository.countByRole(UserRole.admin) <= 1) {
                throw new IllegalStateException("Нельзя заблокировать последнего администратора");
            }
        }

        target.setBanned(true);
        userRepository.save(target);
        authSessionRepository.deleteByUserId(target.getId());
    }

    @Transactional(readOnly = true)
    public List<AdminHistoryMessageDto> getHistory(String token, Long userId) {
        userService.requireStaff(token);
        userService.getUserById(userId);

        List<Message> messages = messageRepository.findAllInUserChats(userId);
        if (messages.isEmpty()) {
            return List.of();
        }

        List<Long> chatIds = messages.stream()
                .map(message -> message.getChat().getId())
                .distinct()
                .toList();

        Map<Long, List<String>> membersByChat = new HashMap<>();
        for (ChatMember member : chatMemberRepository.findByChatIdIn(chatIds)) {
            membersByChat.computeIfAbsent(member.getChat().getId(), key -> new ArrayList<>())
                    .add(member.getUser().getEmail());
        }

        return messages.stream()
                .map(message -> {
                    String sender = message.getSender().getEmail();
                    List<String> members = membersByChat.getOrDefault(
                            message.getChat().getId(), List.of());
                    String receiver = members.stream()
                            .distinct()
                            .filter(email -> !email.equals(sender))
                            .reduce((first, second) -> first + ", " + second)
                            .orElse("—");

                    return new AdminHistoryMessageDto(
                            sender,
                            receiver,
                            message.getContent(),
                            message.getCreatedAt(),
                            message.getImageUrl(),
                            message.getMessageType());
                })
                .toList();
    }
}
