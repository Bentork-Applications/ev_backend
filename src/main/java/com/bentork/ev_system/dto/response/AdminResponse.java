package com.bentork.ev_system.dto.response;

import java.time.LocalDateTime;

import com.bentork.ev_system.model.Admin;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Safe response DTO for Admin accounts.
 * Never exposes password hashes or FCM device tokens.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminResponse {

    private Long id;
    private String name;
    private String email;
    private String mobile;
    private String role;
    private Boolean active;
    private LocalDateTime createdAt;

    public static AdminResponse fromEntity(Admin admin) {
        if (admin == null) {
            return null;
        }
        return AdminResponse.builder()
                .id(admin.getId())
                .name(admin.getName())
                .email(admin.getEmail())
                .mobile(admin.getMobile())
                .role(admin.getRole())
                .active(admin.getActive())
                .createdAt(admin.getCreatedAt())
                .build();
    }
}
