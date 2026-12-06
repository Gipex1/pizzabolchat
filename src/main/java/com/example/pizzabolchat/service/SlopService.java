package com.example.pizzabolchat.service;

import com.example.pizzabolchat.dto.SlopDtos.AnswerEvent;
import com.example.pizzabolchat.dto.SlopDtos.ChatHistory;
import com.example.pizzabolchat.dto.SlopDtos.HistoryMessage;
import com.example.pizzabolchat.dto.SlopDtos.MySlopDto;
import com.example.pizzabolchat.dto.SlopDtos.SlopDto;
import com.example.pizzabolchat.model.Chat;
import com.example.pizzabolchat.model.ChatMember;
import com.example.pizzabolchat.model.ChatTurn;
import com.example.pizzabolchat.model.Message;
import com.example.pizzabolchat.model.Profile;
import com.example.pizzabolchat.model.Rating;
import com.example.pizzabolchat.model.User;
import com.example.pizzabolchat.repository.ChatMemberRepository;
import com.example.pizzabolchat.repository.ChatRepository;
import com.example.pizzabolchat.repository.ChatTurnRepository;
import com.example.pizzabolchat.repository.MessageRepository;
import com.example.pizzabolchat.repository.ProfileRepository;
import com.example.pizzabolchat.repository.RatingRepository;
import com.example.pizzabolchat.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SlopService {

    private static final int MAX_TOKENS = 7;
    private static final int ANSWER_SECONDS = 60;
    private static final int ARCHIVE_AFTER_HOURS = 24;

    private final ChatRepository chatRepository;
    private final ChatTurnRepository chatTurnRepository;
    private final ChatMemberRepository chatMemberRepository;
    private final MessageRepository messageRepository;
    private final ProfileRepository profileRepository;
    private final RatingRepository ratingRepository;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messaging;

    @Transactional
    public SlopDto ask(User user, String question, String imageUrl) {
        String normalizedText = question == null ? "" : question.trim();
        String normalizedImageUrl = normalizeImageUrl(imageUrl);
        if (normalizedText.isEmpty() && normalizedImageUrl == null) {
            throw new IllegalArgumentException("Вопрос не может быть пустым");
        }
        if (normalizedText.length() > 444) {
            throw new IllegalArgumentException("Вопрос слишком длинный (максимум 444 символа)");
        }

        Profile profile = profile(user);
        if (profile.getTokens() == null || profile.getTokens() < 1) {
            throw new IllegalStateException("Не хватает токенов");
        }
        profile.setTokens(profile.getTokens() - 1);
        profileRepository.save(profile);
        push(user, "/queue/tokens", Map.of("tokens", profile.getTokens()));

        Chat chat = chatRepository.save(new Chat());

        ChatTurn turn = new ChatTurn();
        turn.setChat(chat);
        turn.setAsker(user);
        turn.setStatus("waiting");
        turn.setCreatedAt(OffsetDateTime.now());
        turn.setDeadlineAt(OffsetDateTime.now().plusSeconds(ANSWER_SECONDS));
        turn = chatTurnRepository.save(turn);

        Message message = new Message();
        message.setChat(chat);
        message.setSender(user);
        message.setTurn(turn);
        message.setContent(normalizedText);
        message.setImageUrl(normalizedImageUrl);
        message.setMessageType(normalizedImageUrl == null ? "text" : "image");
        messageRepository.save(message);

        addMember(chat, user);

        SlopDto dto = new SlopDto(turn.getId(), normalizedText, null, normalizedImageUrl);
        messaging.convertAndSend("/topic/slops", dto);
        return dto;
    }

    @Transactional(readOnly = true)
    public List<SlopDto> waiting() {
        return chatTurnRepository
                .findByStatusAndResponderIsNullAndDeadlineAtAfter(
                        "waiting", OffsetDateTime.now().minusSeconds(2))
                .stream()
                .map(turn -> new SlopDto(turn.getId(), questionOf(turn), null, questionImageOf(turn)))
                .toList();
    }

    @Transactional
    public List<MySlopDto> recent(User user) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime lastSeen = user.getLastSeenAt();

        if (lastSeen == null || lastSeen.isBefore(now.minusHours(ARCHIVE_AFTER_HOURS))) {
            chatTurnRepository.archiveOldByUserId(
                    user.getId(), OffsetDateTime.now().minusHours(ARCHIVE_AFTER_HOURS));
        }

        user.setLastSeenAt(now);
        userRepository.save(user);

        return chatTurnRepository
                .findRecentByUserId(user.getId())
                .stream()
                .map(turn -> toMySlopDto(turn, user.getId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MySlopDto> my(User user) {
        return chatTurnRepository
                .findMineByUserId(user.getId())
                .stream()
                .map(turn -> toMySlopDto(turn, user.getId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MySlopDto> askedBy(User user) {
        return chatTurnRepository
                .findAskedByUserId(user.getId())
                .stream()
                .map(turn -> toMySlopDto(turn, user.getId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ChatHistory> history(User user) {
        return chatTurnRepository
                .findHistoryByUserId(user.getId())
                .stream()
                .map(turn -> new ChatHistory(
                        turn.getId(),
                        turn.getChat().getId(),
                        turn.getStatus(),
                        turn.getAnsweredAt(),
                        turn.getAsker().getId(),
                        turn.getResponder() == null ? null : turn.getResponder().getId(),
                        messageRepository.findByTurnIdOrderByIdAsc(turn.getId()).stream()
                                .map(message -> new HistoryMessage(
                                        message.getSender().getId().equals(turn.getAsker().getId())
                                                ? "asker"
                                                : "responder",
                                        message.getContent(),
                                        message.getCreatedAt(),
                                        message.getImageUrl()))
                                .toList()))
                .toList();
    }

    @Transactional
    public void clearHistory(User user, Long chatId) {
        OffsetDateTime clearedAt = OffsetDateTime.now();
        if (chatId == null) {
            chatMemberRepository.clearAllForUser(user.getId(), clearedAt);
        } else {
            chatMemberRepository.clearForChat(chatId, user.getId(), clearedAt);
        }
    }

    @Scheduled(fixedDelay = 3600000)
    @Transactional
    public void archiveOldTurns() {
        chatTurnRepository.archiveAllOld(
                OffsetDateTime.now().minusHours(ARCHIVE_AFTER_HOURS));
    }

    private MySlopDto toMySlopDto(ChatTurn turn, Long currentUserId) {
        Message question = messageRepository
                .findFirstByTurnIdAndSenderIdOrderByIdAsc(turn.getId(), turn.getAsker().getId())
                .orElse(null);
        Message answer = turn.getResponder() == null
                ? null
                : messageRepository
                        .findFirstByTurnIdAndSenderIdOrderByIdAsc(turn.getId(), turn.getResponder().getId())
                        .orElse(null);

        return new MySlopDto(
                turn.getId(),
                question == null ? "" : question.getContent(),
                answer == null || answer.getContent() == null || answer.getContent().isBlank()
                        ? null
                        : answer.getContent(),
                turn.getStatus(),
                turn.getAnsweredAt(),
                turn.getResponder() != null,
                question == null ? null : question.getImageUrl(),
                answer == null ? null : answer.getImageUrl(),
                question == null ? null : question.getId(),
                answer == null ? null : answer.getId(),
                turn.getAsker().getId(),
                turn.getResponder() == null ? null : turn.getResponder().getId(),
                answer == null ? 0 : ratingRepository.countLikesByMessageId(answer.getId()),
                answer == null ? 0 : ratingRepository.countDislikesByMessageId(answer.getId()),
                answer != null && ratingRepository.existsByMessageIdAndUserId(answer.getId(), currentUserId));
    }

    @Transactional
    public SlopDto claim(User user, Long turnId) {
        ChatTurn turn = turn(turnId);

        if (!"waiting".equals(turn.getStatus()) || turn.getResponder() != null) {
            throw new IllegalStateException("На этот слоп уже ответили");
        }
        if (turn.getAsker().getId().equals(user.getId())) {
            throw new IllegalStateException("Нельзя отвечать на свой вопрос");
        }

        turn.setResponder(user);
        turn.setDeadlineAt(OffsetDateTime.now().plusSeconds(ANSWER_SECONDS));
        chatTurnRepository.save(turn);
        addMember(turn.getChat(), user);

        return new SlopDto(turn.getId(), questionOf(turn), turn.getDeadlineAt(), questionImageOf(turn));
    }

    @Transactional
    public void answer(User user, Long turnId, String text, String imageUrl) {
        String normalizedText = text == null ? "" : text.trim();
        String normalizedImageUrl = normalizeImageUrl(imageUrl);
        if (normalizedText.isEmpty() && normalizedImageUrl == null) {
            throw new IllegalArgumentException("Ответ не может быть пустым");
        }

        ChatTurn turn = turn(turnId);
        checkClaim(turn, user);

        if (turn.getDeadlineAt() != null
                && turn.getDeadlineAt().plusSeconds(2).isBefore(OffsetDateTime.now())) {
            throw new IllegalStateException("Время вышло");
        }

        Message answer = new Message();
        answer.setChat(turn.getChat());
        answer.setSender(user);
        answer.setTurn(turn);
        answer.setContent(normalizedText);
        answer.setImageUrl(normalizedImageUrl);
        answer.setMessageType(normalizedImageUrl == null ? "text" : "image");
        answer = messageRepository.save(answer);

        turn.setStatus("answered");
        turn.setAnsweredAt(OffsetDateTime.now());
        chatTurnRepository.save(turn);

        addTokens(user, 1);

        push(turn.getAsker(), "/queue/answers", new AnswerEvent(
                turn.getId(), answer.getId(), questionOf(turn), answer.getContent(),
                turn.getAnsweredAt(), answer.getImageUrl(), user.getId()));
    }

    private String normalizeImageUrl(String imageUrl) {
        if (imageUrl == null || imageUrl.isBlank()) {
            return null;
        }
        String url = imageUrl.trim();
        if (url.length() > 2048) {
            throw new IllegalArgumentException("Ссылка на картинку слишком длинная");
        }
        if (!url.startsWith("/api/slops/images/")
                && !url.startsWith("/uploads/")
                && !url.startsWith("http://")
                && !url.startsWith("https://")) {
            throw new IllegalArgumentException("Некорректная ссылка на картинку");
        }
        return url;
    }

    @Transactional
    public void fail(User user, Long turnId) {
        release(turnId, user.getId());
    }

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void expireClaimed() {
        OffsetDateTime limit = OffsetDateTime.now().minusSeconds(3);
        List<ChatTurn> stale = chatTurnRepository
                .findByStatusAndResponderIsNotNullAndDeadlineAtBefore("waiting", limit);

        for (ChatTurn turn : stale) {
            release(turn.getId(), turn.getResponder().getId());
        }
    }

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void expireUnclaimed() {
        List<ChatTurn> expired = chatTurnRepository
                .findByStatusAndResponderIsNullAndDeadlineAtBefore("waiting", OffsetDateTime.now());

        for (ChatTurn turn : expired) {
            turn.setStatus("expired");
            chatTurnRepository.save(turn);

            Map<String, Object> event = Map.of(
                    "type", "expired",
                    "id", turn.getId(),
                    "turnId", turn.getId());
            messaging.convertAndSend("/topic/slops", event);
            push(turn.getAsker(), "/queue/slop-expired", event);
        }
    }

    private void release(Long turnId, Long responderId) {
        ChatTurn turn = turn(turnId);

        if (!"waiting".equals(turn.getStatus()) || turn.getResponder() == null
                || !turn.getResponder().getId().equals(responderId)) {
            return;
        }

        User responder = turn.getResponder();
        turn.setResponder(null);
        turn.setDeadlineAt(OffsetDateTime.now().plusSeconds(ANSWER_SECONDS));
        chatTurnRepository.save(turn);

        addTokens(responder, -2);
        changeRating(responder, -1);
        push(responder, "/queue/penalty",
                Map.of("error", "Ответ не дан: -2 токена, -1 рейтинг"));
    }

    private ChatTurn turn(Long turnId) {
        return chatTurnRepository.findByIdForUpdate(turnId)
                .orElseThrow(() -> new IllegalArgumentException("Слоп не найден"));
    }

    private void checkClaim(ChatTurn turn, User user) {
        if (turn.getResponder() == null || !turn.getResponder().getId().equals(user.getId())) {
            throw new IllegalStateException("Этот слоп закреплён за другим ответчиком");
        }
        if (!"waiting".equals(turn.getStatus())) {
            throw new IllegalStateException("Ответ уже отправлен");
        }
    }

    private void addMember(Chat chat, User user) {
        if (chatMemberRepository.existsByChatIdAndUserId(chat.getId(), user.getId())) {
            return;
        }
        ChatMember member = new ChatMember();
        member.setChat(chat);
        member.setUser(user);
        member.setJoinedAt(OffsetDateTime.now());
        chatMemberRepository.save(member);
    }

    private String questionOf(ChatTurn turn) {
        return messageRepository
                .findFirstByTurnIdAndSenderIdOrderByIdAsc(turn.getId(), turn.getAsker().getId())
                .map(Message::getContent)
                .orElse("");
    }

    private String questionImageOf(ChatTurn turn) {
        return messageRepository
                .findFirstByTurnIdAndSenderIdOrderByIdAsc(turn.getId(), turn.getAsker().getId())
                .map(Message::getImageUrl)
                .orElse(null);
    }

    private String answerOf(ChatTurn turn) {
        if (turn.getResponder() == null) {
            return null;
        }
        return messageRepository
                .findFirstByTurnIdAndSenderIdOrderByIdAsc(turn.getId(), turn.getResponder().getId())
                .map(Message::getContent)
                .filter(content -> content != null && !content.isBlank())
                .orElse(null);
    }

    private String answerImageOf(ChatTurn turn) {
        if (turn.getResponder() == null) {
            return null;
        }
        return messageRepository
                .findFirstByTurnIdAndSenderIdOrderByIdAsc(turn.getId(), turn.getResponder().getId())
                .map(Message::getImageUrl)
                .orElse(null);
    }

    private Profile profile(User user) {
        Profile profile = profileRepository.findByUserId(user.getId());
        if (profile == null) {
            throw new IllegalStateException("Профиль не найден");
        }
        return profile;
    }

    private void addTokens(User user, int delta) {
        Profile profile = profile(user);
        int value = (profile.getTokens() == null ? 0 : profile.getTokens()) + delta;
        profile.setTokens(Math.max(0, Math.min(MAX_TOKENS, value)));
        profileRepository.save(profile);
        push(user, "/queue/tokens", Map.of("tokens", profile.getTokens()));
    }

    private void changeRating(User user, int delta) {
        Profile profile = profile(user);
        int current = profile.getRating() == null ? 0 : profile.getRating().intValue();
        int updated = current+delta;

        profile.setRating(BigDecimal.valueOf(updated));
        profileRepository.save(profile);

        if(updated <= -100 && !user.isBanned()){
            user.setBanned(true);
            userRepository.save(user);
        }

        push(user, "/queue/rating", Map.of("rating", profile.getRating()));
    }

    private void push(User user, String destination, Object payload) {
        messaging.convertAndSendToUser(String.valueOf(user.getId()), destination, payload);
    }
}
