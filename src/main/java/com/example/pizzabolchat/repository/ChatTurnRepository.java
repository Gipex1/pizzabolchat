package com.example.pizzabolchat.repository;

import com.example.pizzabolchat.model.ChatTurn;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface ChatTurnRepository extends JpaRepository<ChatTurn, Long> {

    List<ChatTurn> findByStatus(String status);

    List<ChatTurn> findByAskerIdOrderByIdDesc(Long askerId);

    @Query("select t from ChatTurn t " +
            "where t.asker.id = :userId " +
            "and not exists (select 1 from ChatMember cm " +
            "where cm.chat = t.chat and cm.user.id = :userId " +
            "and cm.clearedAt is not null and t.createdAt <= cm.clearedAt) " +
            "order by t.id desc")
    List<ChatTurn> findAskedByUserId(@Param("userId") Long userId);

    @Query("select t from ChatTurn t " +
            "where (t.asker.id = :userId or t.responder.id = :userId) " +
            "and not exists (select 1 from ChatMember cm " +
            "where cm.chat = t.chat and cm.user.id = :userId " +
            "and cm.clearedAt is not null and t.createdAt <= cm.clearedAt) " +
            "order by t.id desc")
    List<ChatTurn> findMineByUserId(@Param("userId") Long userId);

    List<ChatTurn> findByStatusAndResponderIsNullAndDeadlineAtAfter(
            String status, OffsetDateTime deadline);

    List<ChatTurn> findByStatusAndResponderIsNullAndDeadlineAtBefore(
            String status, OffsetDateTime deadline);

    @Query("select t from ChatTurn t " +
            "where (t.asker.id = :userId or t.responder.id = :userId) " +
            "and t.archived = false " +
            "and not exists (select 1 from ChatMember cm " +
            "where cm.chat = t.chat and cm.user.id = :userId " +
            "and cm.clearedAt is not null and t.createdAt <= cm.clearedAt) " +
            "order by t.id desc")
    List<ChatTurn> findRecentByUserId(@Param("userId") Long userId);

    @Query("select t from ChatTurn t " +
            "where (t.asker.id = :userId or t.responder.id = :userId) " +
            "and not exists (select 1 from ChatMember cm " +
            "where cm.chat = t.chat and cm.user.id = :userId " +
            "and cm.clearedAt is not null and t.createdAt <= cm.clearedAt) " +
            "order by t.id desc")
    List<ChatTurn> findHistoryByUserId(@Param("userId") Long userId);

    @Modifying
    @Query("update ChatTurn t set t.archived = true " +
            "where (t.asker.id = :userId or t.responder.id = :userId) " +
            "and t.archived = false and t.deadlineAt < :limit")
    int archiveOldByUserId(@Param("userId") Long userId, @Param("limit") OffsetDateTime limit);

    @Modifying
    @Query("update ChatTurn t set t.archived = true " +
            "where t.archived = false and t.deadlineAt < :limit")
    int archiveAllOld(@Param("limit") OffsetDateTime limit);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from ChatTurn t where t.id = :id")
    Optional<ChatTurn> findByIdForUpdate(@Param("id") Long id);

    List<ChatTurn> findByStatusAndResponderIsNotNullAndDeadlineAtBefore(
            String status, OffsetDateTime deadline);
}
