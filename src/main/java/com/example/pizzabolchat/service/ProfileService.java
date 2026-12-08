package com.example.pizzabolchat.service;

import com.example.pizzabolchat.model.Profile;
import com.example.pizzabolchat.model.User;
import com.example.pizzabolchat.repository.ProfileRepository;
import com.example.pizzabolchat.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
public class ProfileService {

    private final ProfileRepository profileRepository;
    private final UserRepository userRepository;

    public void createProfile(User user, String username) {
        Profile profile = new Profile();
        profile.setUser(user);
        profile.setUsername(username);
        profile.setRating(BigDecimal.ZERO);
        profileRepository.save(profile);
    }

    public Profile getProfileByUserId(Long userId) {
        Profile profile = profileRepository.findByUserId(userId);
        if (profile == null) {
            throw new RuntimeException("Профиль не найден");
        }
        return profile;
    }
}