package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.service.AdminAudit;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
public class AdminAuditController {
    private final AdminAudit audit;

    public AdminAuditController(AdminAudit audit) { this.audit = audit; }

    @GetMapping("/api/admin/system/audit")
    public ApiResponse<AdminAudit.Page> read(@RequestParam(required = false) String category,
            @RequestParam(required = false) Long actor, @RequestParam(required = false) Long before,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day) {
        UserContext.requireSuperAdmin();
        return ApiResponse.ok(audit.read(category, actor, day, before));
    }
}
