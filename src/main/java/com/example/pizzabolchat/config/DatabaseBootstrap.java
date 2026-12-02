package com.example.pizzabolchat.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class DatabaseBootstrap {

    private final JdbcTemplate jdbcTemplate;

    @EventListener(ApplicationReadyEvent.class)
    public void ensureAdminProtection() {
        try {
            jdbcTemplate.execute("""
                    CREATE OR REPLACE FUNCTION prevent_last_admin_removal()
                    RETURNS TRIGGER AS $$
                    BEGIN
                        IF OLD.role = 'admin' AND (TG_OP = 'DELETE' OR NEW.role <> 'admin') THEN
                            IF (SELECT count(*) FROM users WHERE role = 'admin' AND id <> OLD.id) = 0 THEN
                                RAISE EXCEPTION 'Нельзя удалить или понизить последнего администратора';
                            END IF;
                        END IF;
                        RETURN COALESCE(NEW, OLD);
                    END;
                    $$ LANGUAGE plpgsql
                    """);
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_protect_last_admin ON users");
            jdbcTemplate.execute("""
                    CREATE TRIGGER trg_protect_last_admin
                    BEFORE UPDATE OR DELETE ON users
                    FOR EACH ROW EXECUTE FUNCTION prevent_last_admin_removal()
                    """);
            log.info("Установлена защита последнего администратора на уровне БД");
        } catch (Exception e) {
            log.warn("Не удалось установить DB-триггер защиты администратора: {}", e.getMessage());
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void ensureHistorySupport() {
        try {
            jdbcTemplate.execute("ALTER TABLE chat_members ADD COLUMN IF NOT EXISTS cleared_at timestamptz");
            jdbcTemplate.execute("ALTER TABLE chat_turns ADD COLUMN IF NOT EXISTS created_at timestamptz");
            jdbcTemplate.update("""
                    UPDATE chat_turns
                    SET created_at = COALESCE(answered_at, deadline_at - interval '60 seconds', now())
                    WHERE created_at IS NULL
                    """);
            jdbcTemplate.update("""
                    DELETE FROM chat_members a USING chat_members b
                    WHERE a.id > b.id AND a.chat_id = b.chat_id AND a.user_id = b.user_id
                    """);
            jdbcTemplate.execute("DROP INDEX IF EXISTS idx_chat_mem_us");
            jdbcTemplate.execute("""
                    CREATE UNIQUE INDEX IF NOT EXISTS idx_chat_members_chat_user
                    ON chat_members(chat_id, user_id)
                    """);
            log.info("Подготовлена схема истории чатов (cleared_at, created_at, уникальный индекс)");
        } catch (Exception e) {
            log.warn("Не удалось подготовить схему истории чатов: {}", e.getMessage());
        }
    }
}
