package com.example.pizzabolchat.repository;

import com.example.pizzabolchat.model.ChatMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ChatMemberRepository extends JpaRepository<ChatMember, Long> {

    @Query("""
            select cm from ChatMember cm
            join fetch cm.user
            where cm.chat.id in :chatIds
            """)
    List<ChatMember> findByChatIdIn(@Param("chatIds") Collection<Long> chatIds);
}
