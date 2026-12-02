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
}
