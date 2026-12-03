package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.config.DatabaseConfig;
import com.hms.model.Role;
import com.hms.model.User;
import com.hms.repository.UserRepository;
import org.mindrot.jbcrypt.BCrypt;

import java.util.Arrays;

public class AuthService {
    private final UserRepository userRepository;
    private User currentUser;

    public AuthService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public User login(String username, String plainPassword) {
        if (username == null || username.isBlank() || plainPassword == null || plainPassword.isBlank()) {
            throw new ValidationException("Username and password are required.");
        }
        User user = userRepository.findActiveByUsername(username.trim())
                .orElseThrow(() -> new ValidationException("Invalid username or password."));

        if (!BCrypt.checkpw(plainPassword, user.getPasswordHash())) {
            throw new ValidationException("Invalid username or password.");
        }
        if (user.getBranchId() != 1) throw new ValidationException("Only branch 1 is supported in this release.");
        if (!Boolean.parseBoolean(DatabaseConfig.getProperty("clinic.demo")) && ("admin123".equals(plainPassword) || BCrypt.checkpw("admin123", user.getPasswordHash()))) {
            throw new ValidationException("Demo password disabled. Set a unique password before using this account.");
        }
        this.currentUser = user;
        return user;
    }

    public void logout() {
        this.currentUser = null;
    }

    public User getCurrentUser() {
        if (currentUser == null) {
            throw new ValidationException("No active user session. Please log in first.");
        }
        return currentUser;
    }

    public void requireRole(Role... allowedRoles) {
        User user = getCurrentUser();
        boolean permitted = Arrays.stream(allowedRoles).anyMatch(r -> r == user.getRole());
        if (!permitted) {
            throw new ValidationException("Access denied for role " + user.getRole() + ".");
        }
    }
}