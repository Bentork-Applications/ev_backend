package com.bentork.ev_system.service;

import com.bentork.ev_system.util.PiiMaskingUtil;

import com.bentork.ev_system.model.User;
import com.bentork.ev_system.model.Admin;
import com.bentork.ev_system.repository.UserRepository;
import com.bentork.ev_system.repository.AdminRepository;

import java.util.List;
import java.util.Optional;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepo;

    private final AdminRepository adminRepo;

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        // 1. Try to find User — search by email first (has unique constraint),
        // then fall back to mobile number lookup
        Optional<User> userOpt = userRepo.findByEmail(username);
        if (userOpt.isEmpty()) {
            userOpt = userRepo.findByMobile(username);
        }

        if (userOpt.isPresent()) {
            User user = userOpt.get();

            // Block deactivated users from logging in
            if (user.getActive() != null && !user.getActive()) {
                throw new DisabledException("Your account has been deactivated. Please contact support.");
            }

            // Handle Google OAuth users who may have no password set
            String password = user.getPassword();
            if (password == null || password.isEmpty()) {
                password = "";
            }
            return new org.springframework.security.core.userdetails.User(
                    user.getEmail(),
                    password,
                    List.of(new SimpleGrantedAuthority("ROLE_USER")));
        }

        // 2. Try to find Admin — same approach: email first, then mobile
        Optional<Admin> adminOpt = findAdminByEmailOrMobile(username);
        if (adminOpt.isPresent()) {
            return buildAdminUserDetails(adminOpt.get());
        }

        throw new UsernameNotFoundException("No user or admin found with the provided credentials");
    }

    /**
     * Load an Admin/Dealer account directly, bypassing the users table.
     * Prevents a User account sharing the same email/mobile from shadowing an Admin account.
     */
    public UserDetails loadAdminByUsername(String username) throws UsernameNotFoundException {
        Admin admin = findAdminByEmailOrMobile(username)
                .orElseThrow(() -> new UsernameNotFoundException("No admin found with the provided credentials"));
        return buildAdminUserDetails(admin);
    }

    private Optional<Admin> findAdminByEmailOrMobile(String username) {
        Optional<Admin> adminOpt = adminRepo.findByEmail(username);
        if (adminOpt.isEmpty()) {
            adminOpt = adminRepo.findByMobile(username);
        }
        return adminOpt;
    }

    private UserDetails buildAdminUserDetails(Admin admin) {
        // Block deactivated admins/dealers from logging in or using existing JWTs
        if (admin.getActive() != null && !admin.getActive()) {
            throw new DisabledException("Your account has been deactivated. Please contact support.");
        }

        String role = admin.getRole();
        if (role == null || role.trim().isEmpty()) {
            throw new DisabledException("Your account role has not been assigned yet. Please contact an administrator.");
        }
        return new org.springframework.security.core.userdetails.User(
                admin.getEmail(),
                admin.getPassword(),
                List.of(new SimpleGrantedAuthority(role)));
    }
}