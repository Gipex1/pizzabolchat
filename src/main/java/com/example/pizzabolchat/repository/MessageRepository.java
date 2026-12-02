package com.example.pizzabolchat.repository;

import com.example.pizzabolchat.model.Message;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MessageRepository extends JpaRepository<Message, Long> {

    Optional<Message> findFirstByTurnIdAndSenderIdOrderByIdAsc(Long turnId, Long senderId);

    List<Message> findByTurnIdOrderByIdAsc(Long turnId);

    @Query("""
            select m from Message m
            join fetch m.sender
            join fetch m.chat
            where m.chat.id in (
                select cm.chat.id from ChatMember cm where cm.user.id = :userId
            )
            order by m.createdAt asc, m.id asc
            """)
    List<Message> findAllInUserChats(@Param("userId") Long userId);
}
