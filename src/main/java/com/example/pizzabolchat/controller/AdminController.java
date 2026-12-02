package com.example.pizzabolchat.controller;

import com.example.pizzabolchat.dto.LoginRequest;
import com.example.pizzabolchat.exception.AuthException;
import com.example.pizzabolchat.service.AdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest request) {
        try {
            return ResponseEntity.ok(adminService.login(request.email(), request.password()));
        } catch (RuntimeException e) {
            return error(HttpStatus.UNAUTHORIZED, e.getMessage());
        }
    }

    @GetMapping("/users")
    public ResponseEntity<?> users(
            @RequestHeader(value = "Authorization", required = false) String authHeader
    ) {
        try {
            return ResponseEntity.ok(adminService.getUsers(tokenFrom(authHeader)));
        } catch (AuthException e) {
            return error(HttpStatus.UNAUTHORIZED, e.getMessage());
        }
    }

    @GetMapping("/users/{id}/history")
    public ResponseEntity<?> history(
            @PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String authHeader
    ) {
        try {
            return ResponseEntity.ok(adminService.getHistory(tokenFrom(authHeader), id));
        } catch (AuthException e) {
            return error(HttpStatus.UNAUTHORIZED, e.getMessage());
        } catch (RuntimeException e) {
            return error(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }

    @PostMapping("/users/{id}/ban")
    public ResponseEntity<?> ban(
            @PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String authHeader
    ) {
        try {
            adminService.ban(tokenFrom(authHeader), id);
            return ResponseEntity.ok(Map.of("message", "Пользователь заблокирован"));
        } catch (AuthException e) {
            return error(HttpStatus.UNAUTHORIZED, e.getMessage());
        } catch (IllegalStateException e) {
            return error(HttpStatus.CONFLICT, e.getMessage());
        } catch (RuntimeException e) {
            return error(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }

    @PostMapping("/users/{id}/unban")
    public ResponseEntity<?> unban(
            @PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String authHeader
    ) {
        try {
            adminService.unban(tokenFrom(authHeader), id);
            return ResponseEntity.ok(Map.of("message", "Пользователь разблокирован"));
        } catch (AuthException e) {
            return error(HttpStatus.UNAUTHORIZED, e.getMessage());
        } catch (RuntimeException e) {
            return error(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }

    private String tokenFrom(String authHeader) {
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            throw new AuthException("Токен не передан");
        }
        return authHeader.substring(7);
    }

    private ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
