package com.bentork.ev_system.dto.response;

import com.bentork.ev_system.model.Admin;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Safe response DTO for CRM staff assignment and filtering.
 * Excludes sensitive fields (password, fcmToken, mobile).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CrmStaffResponse {

    private Long id;
    private String name;
    private String email;
    private String role;
    private Boolean active;

    public static CrmStaffResponse fromEntity(Admin admin) {
        if (admin == null) {
            return null;
        }
        return CrmStaffResponse.builder()
                .id(admin.getId())
                .name(admin.getName())
                .email(admin.getEmail())
                .role(admin.getRole())
                .active(admin.getActive())
                .build();
    }
}
