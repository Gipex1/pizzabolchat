package com.example.pizzabolchat.repository;

import com.example.pizzabolchat.model.ChatMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

public interface ChatMemberRepository extends JpaRepository<ChatMember, Long> {

    boolean existsByChatIdAndUserId(Long chatId, Long userId);

    @Query("""
            select cm from ChatMember cm
            join fetch cm.user
            where cm.chat.id in :chatIds
            """)
    List<ChatMember> findByChatIdIn(@Param("chatIds") Collection<Long> chatIds);

    @Modifying
    @Query("update ChatMember cm set cm.clearedAt = :clearedAt where cm.user.id = :userId")
    int clearAllForUser(@Param("userId") Long userId, @Param("clearedAt") OffsetDateTime clearedAt);

    @Modifying
    @Query("""
            update ChatMember cm set cm.clearedAt = :clearedAt
            where cm.chat.id = :chatId and cm.user.id = :userId
            """)
    int clearForChat(@Param("chatId") Long chatId,
                     @Param("userId") Long userId,
                     @Param("clearedAt") OffsetDateTime clearedAt);
}
