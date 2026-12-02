package com.example.pizzabolchat.config;

import com.example.pizzabolchat.model.Profile;
import com.example.pizzabolchat.model.User;
import com.example.pizzabolchat.model.UserRole;
import com.example.pizzabolchat.repository.ProfileRepository;
import com.example.pizzabolchat.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Slf4j
@Component
@RequiredArgsConstructor
public class AdminInitializer implements ApplicationRunner {

    private final UserRepository userRepository;
    private final ProfileRepository profileRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${INIT_ADMIN_EMAIL:}")
    private String initAdminEmail;

    @Value("${INIT_ADMIN_PASSWORD:}")
    private String initAdminPassword;

    @Override
    public void run(ApplicationArguments args) {
        try {
            bootstrap();
        } catch (Exception e) {
            log.error("Не удалось создать начального администратора: {}", e.getMessage(), e);
        }
    }

    private void bootstrap() {
        if (isBlank(initAdminEmail) || isBlank(initAdminPassword)) {
            return;
        }

        if (userRepository.countByRole(UserRole.admin) > 0) {
            return;
        }

        String email = initAdminEmail.trim();
        User user = userRepository.findByEmail(email);

        if (user == null) {
            user = new User();
            user.setEmail(email);
            user.setPasswordHash(passwordEncoder.encode(initAdminPassword));
            user.setRole(UserRole.admin);
            user = userRepository.save(user);
            ensureProfile(user, email);
            log.info("Создан начальный администратор {}", email);
            return;
        }

        user.setRole(UserRole.admin);
        userRepository.save(user);
        ensureProfile(user, email);
        log.info("Пользователь {} назначен администратором", email);
    }

    private void ensureProfile(User user, String email) {
        if (profileRepository.findByUserId(user.getId()) != null) {
            return;
        }

        Profile profile = new Profile();
        profile.setUser(user);
        profile.setUsername(email.split("@")[0]);
        profile.setAvatarUrl("#");
        profile.setRating(BigDecimal.ZERO);
        profileRepository.save(profile);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
