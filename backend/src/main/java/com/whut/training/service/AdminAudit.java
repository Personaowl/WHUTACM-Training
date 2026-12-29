package com.whut.training.service;

import com.whut.training.domain.entity.User;
import com.whut.training.exception.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
public class AdminAudit {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int PAGE_SIZE = 25;
    private final JdbcTemplate jdbc;

    public AdminAudit(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Entry(long id, long created, long actor, String role, String category, String action,
                        String target, Integer status, String summary) {}
    public record Page(List<Entry> entries, boolean more) {}

    public String begin(User actor, String category, String action, String target) {
        String operation = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO admin_audit(operation_id, created_ms, actor_id, actor_role, category, action_name, target_label, summary)
                VALUES(?, ?, ?, ?, ?, ?, ?, '尚未确认结果')
                """, operation, System.currentTimeMillis(), actor.getId(), actor.getRole().name(), category, action, target);
        return operation;
    }

    public void finish(String operation, int status, String summary) {
        jdbc.update("UPDATE admin_audit SET http_status=?, summary=? WHERE operation_id=? AND http_status IS NULL",
                status, summary, operation);
    }

    public Page read(String category, Long actor, LocalDate day, Long before) {
        var sql = new StringBuilder("SELECT * FROM admin_audit WHERE 1=1");
        var args = new ArrayList<>();
        if (category != null && !category.isBlank()) {
            if (category.length() > 24) throw new BusinessException(400, "无效的操作类别");
            sql.append(" AND category=?");
            args.add(category);
        }
        if (actor != null) {
            sql.append(" AND actor_id=?");
            args.add(actor);
        }
        if (day != null) {
            sql.append(" AND created_ms>=? AND created_ms<?");
            args.add(day.atStartOfDay(ZONE).toInstant().toEpochMilli());
            args.add(day.plusDays(1).atStartOfDay(ZONE).toInstant().toEpochMilli());
        }
        if (before != null) {
            sql.append(" AND id<?");
            args.add(before);
        }
        sql.append(" ORDER BY id DESC LIMIT ?");
        args.add(PAGE_SIZE + 1);
        var rows = jdbc.query(sql.toString(), (rs, n) -> new Entry(rs.getLong("id"), rs.getLong("created_ms"),
                rs.getLong("actor_id"), rs.getString("actor_role"), rs.getString("category"),
                rs.getString("action_name"), rs.getString("target_label"),
                rs.getObject("http_status", Integer.class), rs.getString("summary")), args.toArray());
        boolean more = rows.size() > PAGE_SIZE;
        return new Page(more ? rows.subList(0, PAGE_SIZE) : rows, more);
    }
}
