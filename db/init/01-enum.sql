DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'type_user_role') THEN
        CREATE TYPE type_user_role AS ENUM ('user', 'moderator', 'admin');
    END IF;
END $$;
