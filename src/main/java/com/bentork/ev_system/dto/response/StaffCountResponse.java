package com.bentork.ev_system.dto.response;

import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StaffCountResponse {

    private long totalStaff;
    private long totalActiveAccounts;
    private long adminCount;
    private long adminStaffCount;
    private long salesAdminCount;
    private long productionAdminCount;
    private long scmAdminCount;
    private long dealerCount;
    private Map<String, Long> byRole;

    public long getCount() {
        return totalStaff;
    }
}
