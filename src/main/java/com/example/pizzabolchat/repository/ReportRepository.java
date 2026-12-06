package com.example.pizzabolchat.repository;

import com.example.pizzabolchat.model.Reports;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ReportRepository extends JpaRepository<Reports, Long> {

    @Query("""
            select count(r) from Reports r
            where r.chat.id = :chatId
              and r.reporter.id = :reporterId
              and r.reportedUser.id = :reportedUserId
              and r.status = 'pending'
            """)
    long countPendingByChatAndReporterAndReportedUser(
            @Param("chatId") Long chatId,
            @Param("reporterId") Long reporterId,
            @Param("reportedUserId") Long reportedUserId);

    @Query("""
            select r.reportedUser.id, count(r) from Reports r
            where r.status = 'pending'
            group by r.reportedUser.id
            """)
    List<Object[]> findPendingCountsByReportedUser();
}
