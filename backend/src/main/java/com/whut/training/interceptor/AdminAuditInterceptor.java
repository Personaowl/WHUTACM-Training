package com.whut.training.interceptor;

import com.whut.training.common.TimeProvider;
import com.whut.training.context.UserContext;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.service.AdminAudit;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;

@Component
public class AdminAuditInterceptor implements HandlerInterceptor, WebMvcConfigurer {
    private static final String KEY = AdminAuditInterceptor.class.getName();
    private final AdminAudit audit;
    private final JdbcTemplate jdbc;
    private final TimeProvider clock;

    public AdminAuditInterceptor(AdminAudit audit, JdbcTemplate jdbc, TimeProvider clock) {
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/admin/**", "/api/team-training-contests/**");
    }

    private record Action(String category, String name, String target) {}
    private record Context(String id, Action action, Map<String, String> before) {}

    // Use resolved route templates, never store request bodies, URLs, headers or filenames.
    private Action identify(HttpServletRequest request) {
        var vars = (Map<?, ?>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        String id = safe(vars, "id", "[0-9]{1,19}");
        String member = "用户 #" + id;
        String user = "用户 #" + safe(vars, "userId", "[0-9]{1,19}");
        String contest = "比赛 #" + id;
        String route = request.getMethod() + " " + request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        return switch (route) {
            case "POST /api/admin/users" -> new Action("成员", "创建账号", "新用户");
            case "PUT /api/admin/users/{id}/role" -> new Action("成员", "修改角色", member);
            case "PUT /api/admin/users/{id}/member-type" -> new Action("成员", "修改成员身份", member);
            case "PATCH /api/admin/users/{id}/school-profile" -> new Action("成员", "修改校内资料", member);
            case "POST /api/admin/users/{id}/reset-password" -> new Action("成员", "重置密码", member);
            case "POST /api/admin/daily-problem/regenerate" -> new Action("题目", "重新生成每日题", clock.today().toString());
            case "POST /api/admin/daily-problem/redraw" -> {
                String slot = request.getParameter("slot");
                yield new Action("题目", "重抽每日题", date(request, "date") +
                        (slot != null && slot.matches("(?i)easy|mid|hard") ? " · " + slot.toUpperCase(Locale.ROOT) : ""));
            }
            case "POST /api/admin/problem-lists/{id}/review" -> new Action("题目", "审核题单", "题单 #" + id);
            case "POST /api/admin/weekly-training/{userId}/review" ->
                    new Action("训练", "审核周训练", user + " · " + date(request, "week"));
            case "PATCH /api/admin/atcoder-abc/setting" -> new Action("训练", "修改 ABC 规则", "ABC");
            case "PATCH /api/admin/atcoder-abc/{contestId}/members/{userId}/exemption" ->
                    new Action("训练", "修改 ABC 豁免", user + " · " + safe(vars, "contestId", "abc[0-9]{1,8}"));
            case "POST /api/admin/atcoder-abc/refresh" -> new Action("训练", "刷新 ABC", "ABC");
            case "GET /api/admin/weekly-training/poster" ->
                    new Action("训练", "预览周报长图", date(request,"week"));
            case "GET /api/admin/training-dashboard/weekly-export" ->
                    new Action("训练", "导出周训练", date(request, "week"));
            case "POST /api/admin/training-dashboard/export" -> new Action("训练", "导出训练统计", "训练看板");
            case "POST /api/team-training-contests" -> new Action("训练赛", "创建训练赛", "新比赛");
            case "PUT /api/team-training-contests/{id}" -> new Action("训练赛", "编辑训练赛", contest);
            case "DELETE /api/team-training-contests/{id}" -> new Action("训练赛", "删除训练赛", contest);
            case "POST /api/team-training-contests/{id}/standings/sync" -> new Action("训练赛", "同步榜单", contest);
            case "POST /api/team-training-contests/{id}/editorials" -> new Action("训练赛", "上传题解", contest);
            case "DELETE /api/team-training-contests/{id}/editorials/{fileId}" ->
                    new Action("训练赛", "删除题解", contest + " · 文件 #" + safe(vars, "fileId", "[0-9]{1,19}"));
            case "POST /api/admin/contests/sync" -> new Action("系统", "同步比赛", "赛程与归档");
            case "POST /api/admin/system/tasks/{key}/run" ->
                    new Action("系统", "手动执行任务", safe(vars, "key", "daily|pool|archive|roster|abc"));
            case "POST /api/admin/system/weekly-briefing" -> new Action("系统", "周报入队", date(request, "week"));
            default -> null;
        };
    }

    private String safe(Map<?, ?> vars, String key, String pattern) {
        return vars != null && vars.get(key) instanceof String s && s.matches(pattern) ? s : "—";
    }

    private String date(HttpServletRequest request, String param) {
        String value = request.getParameter(param);
        if (value == null || value.isBlank()) return clock.today().toString();
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return "—";
        try {
            var day = LocalDate.parse(value);
            return ("week".equals(param) ? day.with(DayOfWeek.MONDAY) : day).toString();
        } catch (java.time.DateTimeException ex) { return "—"; }
    }

    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        var actor = UserContext.getCurrentUser();
        if (actor == null || actor.getRole() != UserRole.ADMIN && actor.getRole() != UserRole.SUPER_ADMIN) return true;
        Action op = identify(request);
        if (op == null) return true;
        var before = snapshot(op, request);
        String id = audit.begin(actor, op.category(), op.name(), op.target());
        request.setAttribute(KEY, new Context(id, op, before));
        return true;
    }

    @Override public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        if (!(request.getAttribute(KEY) instanceof Context context)) return;
        int status = ex == null ? response.getStatus() : 500;
        try {
            String summary = status >= 400 ? "请求失败 · HTTP " + status :
                    changes(context.action(), context.before(), snapshot(context.action(), request));
            audit.finish(context.id(), status, summary);
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger(getClass()).error("Audit result unavailable: {}", context.id());
        } finally {
            request.removeAttribute(KEY);
        }
    }

    private Map<String, String> snapshot(Action op, HttpServletRequest request) {
        try {
            var vars = (Map<?, ?>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
            var fields = new LinkedHashMap<String, String>();
            if (op.target().contains("—")) return fields;
            String id = safe(vars, "id", "[0-9]{1,19}");
            String uid = safe(vars, "userId", "[0-9]{1,19}");
            switch (op.name()) {
                case "修改角色", "修改成员身份" ->
                    jdbc.query("SELECT role, member_type FROM users WHERE id=?", rs -> {
                        if (op.name().equals("修改角色")) fields.put("角色", rs.getString(1));
                        else fields.put("身份", rs.getString(2));
                    }, Long.parseLong(id));
                case "修改校内资料" ->
                    jdbc.query("SELECT real_name, college, class_name FROM users WHERE id=?", rs -> {
                        fields.put("姓名", rs.getString(1));
                        fields.put("学院", rs.getString(2));
                        fields.put("班级", rs.getString(3));
                    }, Long.parseLong(id));
                case "重新生成每日题", "重抽每日题" ->
                    jdbc.query("SELECT slot, contest_id, problem_index FROM daily_problem_slot WHERE date=? AND is_redrawn=0", rs -> {
                        String slot = rs.getString(1);
                        String index = rs.getString(3);
                        if (slot.matches("(?i)easy|mid|hard") && index.matches("[A-Za-z0-9]{1,8}"))
                            fields.put(slot.toUpperCase(Locale.ROOT), rs.getInt(2) + index);
                    }, op.target().substring(0, 10));
                case "审核题单" ->
                    jdbc.query("SELECT review_status FROM problem_list WHERE id=?", rs -> {
                        fields.put("审核", rs.getString(1));
                    }, Long.parseLong(id));
                case "审核周训练" ->
                    jdbc.query("SELECT review_status, manual_status FROM weekly_training_record WHERE user_id=? AND week_start=?", rs -> {
                        fields.put("审核", rs.getString(1));
                        fields.put("手动状态", rs.getString(2));
                    }, Long.parseLong(uid), date(request, "week"));
                case "修改 ABC 豁免" ->
                    jdbc.query("SELECT exempted FROM atcoder_requirement_member WHERE user_id=? AND contest_id=?", rs -> {
                        fields.put("豁免", rs.getBoolean(1) ? "是" : "否");
                    }, Long.parseLong(uid), safe(vars, "contestId", "abc[0-9]{1,8}"));
                case "修改 ABC 规则" ->
                    jdbc.query("SELECT enabled_since_seconds, minimum_ac_count, grace_hours FROM atcoder_tracking_setting WHERE id=1", rs -> {
                        fields.put("统计", rs.getObject(1) == null ? "关闭" : "开启");
                        fields.put("最低通过数", rs.getString(2));
                        fields.put("宽限小时", rs.getString(3));
                    });
                case "删除训练赛", "编辑训练赛" ->
                    jdbc.query("SELECT contest_id FROM team_training_contest WHERE id=?", rs -> {
                        if (rs.getString(1).matches("[0-9]{1,18}")) fields.put("CF", rs.getString(1));
                    }, Long.parseLong(id));
                case "删除题解" ->
                    jdbc.query("SELECT id FROM team_training_editorial WHERE training_id=? AND id=?", rs -> {
                        fields.put("题解", "已上传");
                    }, Long.parseLong(id), Long.parseLong(safe(vars, "fileId", "[0-9]{1,19}")));
            }
            return fields;
        } catch (RuntimeException failure) {
            return Map.of("快照", "不可用");
        }
    }

    private String changes(Action op, Map<String, String> before, Map<String, String> after) {
        if (before.containsKey("快照") || after.containsKey("快照")) return "请求成功，变更快照不可用";
        var keys = new LinkedHashSet<>(before.keySet());
        keys.addAll(after.keySet());
        var descriptions = new ArrayList<String>();
        for (String key : keys) {
            String old = before.get(key), next = after.get(key);
            if (Objects.equals(old, next)) continue;
            if (op.name().equals("修改校内资料")) {
                descriptions.add(key + (next == null ? "已清空" : old == null ? "已填写" : "已修改"));
            } else {
                descriptions.add(key + "：" + Objects.toString(old, "无") + " → " + Objects.toString(next, "无"));
            }
        }
        if (!descriptions.isEmpty()) return String.join("；", descriptions);
        if (op.name().equals("手动执行任务") || op.name().equals("同步比赛")) return "请求已受理，结果见任务中心";
        return "请求成功";
    }
}
