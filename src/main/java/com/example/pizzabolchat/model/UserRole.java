package com.example.pizzabolchat.model;

public enum UserRole {
    user,
    moderator,
    admin;

    public boolean isStaff() {
        return this == moderator || this == admin;
    }
}
