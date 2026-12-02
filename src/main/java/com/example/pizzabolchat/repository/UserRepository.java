package com.example.pizzabolchat.repository;

import com.example.pizzabolchat.model.User;
import com.example.pizzabolchat.model.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    User findByEmail(String email);

    long countByRole(UserRole role);
}
