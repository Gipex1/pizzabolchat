package com.example.pizzabolchat.repository;

import com.example.pizzabolchat.model.Rating;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RatingRepository extends JpaRepository<Rating, Long> {
    boolean existsByMessageIdAndUserId(Long messageId, Long userId);

    @Query("select count(r) from Rating r where r.message.id = :messageId and r.score > 0")
    long countLikesByMessageId(@Param("messageId") Long messageId);

    @Query("select count(r) from Rating r where r.message.id = :messageId and r.score < 0")
    long countDislikesByMessageId(@Param("messageId") Long messageId);
}